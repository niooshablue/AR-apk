package com.arbook.viewer

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.graphics.Color
import android.hardware.display.DisplayManager
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.os.Bundle
import android.os.SystemClock
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.ar.core.ArCoreApk
import com.google.ar.core.AugmentedImage
import com.google.ar.core.AugmentedImageDatabase
import com.google.ar.core.Config
import com.google.ar.core.Session
import com.google.ar.core.TrackingState
import com.google.ar.core.exceptions.CameraNotAvailableException
import com.google.ar.core.exceptions.UnavailableDeviceNotCompatibleException
import com.google.ar.core.exceptions.UnavailableException
import com.google.ar.core.exceptions.UnavailableUserDeclinedInstallationException
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.min

/**
 * قرارداد نام‌گذاری تصاویر مرجع در assets/references :
 *   model_<نام>.jpg            ->  نمایش assets/models/<نام>.obj
 *   video_<نام>.jpg            ->  پخش assets/videos/<نام>.mp4
 *   اختیاری: پسوند __w<سانتی‌متر> قبل از .jpg برای عرض واقعی تصویر چاپی، مثلاً video_cover__w15.jpg
 */
class MainActivity : AppCompatActivity(), GLSurfaceView.Renderer {

    private enum class RefType { MODEL, VIDEO }
    private data class RefInfo(val type: RefType, val asset: String)

    private lateinit var glView: GLSurfaceView
    private lateinit var statusView: TextView
    private lateinit var displayManager: DisplayManager

    private var session: Session? = null
    private var installRequested = false
    private var permissionAsked = false

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (!granted) setStatus("برای استفاده از واقعیت افزوده، مجوز دوربین لازم است.\nاز تنظیمات برنامه مجوز را فعال کنید.")
        }

    private val background = BackgroundRenderer()
    private val modelRenderer = ModelRenderer()
    private val videoRenderer = VideoRenderer()

    @Volatile private var refs: Map<String, RefInfo> = emptyMap()
    @Volatile private var idleMessage = ""
    private val meshes = HashMap<String, Mesh>()
    private val videos = HashMap<String, VideoOverlay>()

    @Volatile private var viewportChanged = false
    private var viewportWidth = 0
    private var viewportHeight = 0

    private val projMatrix = FloatArray(16)
    private val viewMatrix = FloatArray(16)
    private val vpMatrix = FloatArray(16)
    private val poseMatrix = FloatArray(16)
    private var lastStatus = ""

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) {}
        override fun onDisplayRemoved(displayId: Int) {}
        override fun onDisplayChanged(displayId: Int) {
            viewportChanged = true
        }
    }

    // ---------------------------------------------------------------- lifecycle

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        displayManager = getSystemService(DISPLAY_SERVICE) as DisplayManager

        glView = GLSurfaceView(this).apply {
            setEGLContextClientVersion(2)
            setEGLConfigChooser(8, 8, 8, 8, 16, 0)
            setRenderer(this@MainActivity)
            renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
            setWillNotDraw(false)
        }

        statusView = TextView(this).apply {
            setTextColor(Color.WHITE)
            setBackgroundColor(0xAA000000.toInt())
            textSize = 15f
            gravity = Gravity.CENTER
            setPadding(32, 24, 32, 24)
            textDirection = View.TEXT_DIRECTION_LOCALE
            text = "در حال راه‌اندازی..."
        }

        val root = FrameLayout(this)
        root.addView(
            glView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        root.addView(
            statusView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            )
        )
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        if (session == null && !createSession()) return
        try {
            session?.resume()
        } catch (e: CameraNotAvailableException) {
            setStatus("دوربین در دسترس نیست. برنامه‌های دیگر را ببندید و دوباره امتحان کنید.")
            session?.close()
            session = null
            return
        } catch (e: Exception) {
            setStatus("خطا در شروع ARCore: ${e.message}")
            session?.close()
            session = null
            return
        }
        glView.onResume()
        displayManager.registerDisplayListener(displayListener, null)
        viewportChanged = true
    }

    override fun onPause() {
        super.onPause()
        displayManager.unregisterDisplayListener(displayListener)
        if (session != null) {
            glView.onPause()
            session?.pause()
        }
    }

    override fun onDestroy() {
        videos.values.forEach { it.release() }
        videos.clear()
        session?.close()
        session = null
        super.onDestroy()
    }

    // ---------------------------------------------------------------- session setup

    private fun createSession(): Boolean {
        try {
            when (ArCoreApk.getInstance().requestInstall(this, !installRequested)) {
                ArCoreApk.InstallStatus.INSTALL_REQUESTED -> {
                    installRequested = true
                    return false
                }
                ArCoreApk.InstallStatus.INSTALLED -> {}
            }

            if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                != PackageManager.PERMISSION_GRANTED
            ) {
                if (!permissionAsked) {
                    permissionAsked = true
                    permissionLauncher.launch(Manifest.permission.CAMERA)
                }
                return false
            }

            val s = Session(this)
            val (db, report) = buildDatabase(s)
            val config = Config(s)
            config.setUpdateMode(Config.UpdateMode.LATEST_CAMERA_IMAGE)
            config.setFocusMode(Config.FocusMode.AUTO)
            config.setPlaneFindingMode(Config.PlaneFindingMode.DISABLED)
            config.setLightEstimationMode(Config.LightEstimationMode.DISABLED)
            config.setAugmentedImageDatabase(db)
            s.configure(config)
            session = s
            idleMessage = report
            setStatus(report)
            return true
        } catch (e: UnavailableDeviceNotCompatibleException) {
            setStatus("این دستگاه از ARCore پشتیبانی نمی‌کند.")
        } catch (e: UnavailableUserDeclinedInstallationException) {
            setStatus("برای اجرای برنامه باید «Google Play Services for AR» نصب شود.")
        } catch (e: UnavailableException) {
            setStatus("ARCore در دسترس نیست: ${e.message}")
        } catch (e: Exception) {
            setStatus("خطا: ${e.message}")
        }
        return false
    }

    private fun buildDatabase(s: Session): Pair<AugmentedImageDatabase, String> {
        val db = AugmentedImageDatabase(s)
        val map = HashMap<String, RefInfo>()
        val problems = ArrayList<String>()
        val nameRegex = Regex("^(model|video)_(.+?)(?:__w(\\d+(?:\\.\\d+)?))?$", RegexOption.IGNORE_CASE)

        val files = (assets.list("references") ?: emptyArray()).filter {
            val n = it.lowercase()
            n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png")
        }.sorted()

        for (file in files) {
            val base = file.substringBeforeLast('.')
            val m = nameRegex.matchEntire(base)
            if (m == null) {
                problems.add("• $file: نام باید با model_ یا video_ شروع شود")
                continue
            }
            val type = if (m.groupValues[1].equals("model", ignoreCase = true)) RefType.MODEL else RefType.VIDEO
            val asset = m.groupValues[2]
            val widthCm = m.groupValues[3]
            try {
                val bmp = assets.open("references/$file").use { BitmapFactory.decodeStream(it) }
                    ?: throw IllegalStateException("تصویر خوانده نشد")
                if (widthCm.isNotEmpty()) db.addImage(base, bmp, widthCm.toFloat() / 100f)
                else db.addImage(base, bmp)
                map[base] = RefInfo(type, asset)
            } catch (e: Exception) {
                problems.add("• $file: ${e.javaClass.simpleName} ${e.message ?: ""}".trim())
            }
        }
        refs = map

        val sb = StringBuilder()
        if (map.isEmpty()) {
            sb.append("هیچ تصویر مرجع معتبری پیدا نشد.\nتصاویر را در app/src/main/assets/references قرار دهید.")
        } else {
            sb.append("${map.size} تصویر مرجع بارگذاری شد.\nدوربین را روی تصویر مورد نظر بگیرید.")
        }
        if (problems.isNotEmpty()) sb.append("\n\nمشکل در:\n").append(problems.joinToString("\n"))
        return Pair(db, sb.toString())
    }

    // ---------------------------------------------------------------- GL renderer

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        // بافت‌های قبلی با از دست رفتن context نامعتبر شده‌اند
        videos.values.forEach { it.release() }
        videos.clear()
        background.init()
        modelRenderer.init()
        videoRenderer.init()
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES20.glViewport(0, 0, width, height)
        viewportWidth = width
        viewportHeight = height
        viewportChanged = true
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        val s = session ?: return

        if (viewportChanged) {
            val rotation = displayManager.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: 0
            s.setDisplayGeometry(rotation, viewportWidth, viewportHeight)
            viewportChanged = false
        }
        s.setCameraTextureName(background.textureId)

        val frame = try {
            s.update()
        } catch (e: CameraNotAvailableException) {
            return
        } catch (e: Exception) {
            return
        }

        background.draw(frame)

        val camera = frame.camera
        if (camera.trackingState != TrackingState.TRACKING) {
            videos.values.forEach { it.setPlaying(false) }
            return
        }

        camera.getProjectionMatrix(projMatrix, 0, 0.05f, 100f)
        camera.getViewMatrix(viewMatrix, 0)
        Matrix.multiplyMM(vpMatrix, 0, projMatrix, 0, viewMatrix, 0)

        val angle = (SystemClock.uptimeMillis() % 6000L) / 6000f * 360f
        val visible = HashSet<String>()

        for (img in s.getAllTrackables(AugmentedImage::class.java)) {
            if (img.trackingState != TrackingState.TRACKING) continue
            if (img.trackingMethod != AugmentedImage.TrackingMethod.FULL_TRACKING) continue
            val ref = refs[img.name] ?: continue
            visible.add(img.name)
            img.centerPose.toMatrix(poseMatrix, 0)

            when (ref.type) {
                RefType.MODEL -> {
                    val mesh = meshes.getOrPut(ref.asset) { MeshFactory.load(this, ref.asset) }
                    val size = min(img.extentX, img.extentZ) * 0.8f
                    modelRenderer.draw(mesh, vpMatrix, poseMatrix, size, angle)
                }
                RefType.VIDEO -> {
                    val video = videos.getOrPut(img.name) {
                        VideoOverlay(this, "videos/${ref.asset}.mp4").also { it.init() }
                    }
                    video.setPlaying(true)
                    video.updateTexture()
                    if (video.hasFrame) {
                        videoRenderer.draw(video, vpMatrix, poseMatrix, img.extentX, img.extentZ)
                    }
                }
            }
        }

        // ویدیوهایی که دیگر در دید نیستند متوقف می‌شوند
        for ((name, video) in videos) {
            if (name !in visible) video.setPlaying(false)
        }

        val text = if (visible.isEmpty()) idleMessage else "✔ شناسایی شد: ${visible.joinToString()}"
        if (text != lastStatus) {
            lastStatus = text
            setStatus(text)
        }
    }

    private fun setStatus(msg: String) {
        runOnUiThread { statusView.text = msg }
    }
}
