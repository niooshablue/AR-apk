package com.arbook.viewer

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.os.Bundle
import android.os.SystemClock
import android.content.ContentValues
import android.provider.MediaStore
import android.view.GestureDetector
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import java.nio.ByteBuffer
import java.nio.ByteOrder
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
import kotlin.math.max
import kotlin.math.min

/**
 * هر تصویر مرجع در ۴ جهت (۰، ۹۰، ۱۸۰، ۲۷۰ درجه) به پایگاه‌دادهٔ ARCore اضافه می‌شود
 * تا شناسایی به جهت گرفتن گوشی (عمودی/افقی) یا چرخش کتاب وابسته نباشد.
 * نام ورودی‌ها:  "<CODE>/<id>#<k>"  که k تعداد چرخش ۹۰ درجهٔ ساعتگرد تصویر است.
 */
class ArActivity : AppCompatActivity(), GLSurfaceView.Renderer {

    private data class ItemRef(val title: String, val type: String, val content: String)

    private lateinit var glView: GLSurfaceView
    private lateinit var statusView: TextView
    private lateinit var scanFrame: ScanFrameView
    private lateinit var muteBtn: ImageButton

    // تعامل کاربر
    @Volatile private var muted = false
    @Volatile private var videosPaused = false
    @Volatile private var userAngle = 0f
    @Volatile private var userScale = 1f
    @Volatile private var lastTouchMs = 0L
    @Volatile private var captureRequested = false
    private var autoAngle = 0f
    private var lastFrameMs = 0L
    private var lastDetected = false
    private var lastDrawnKeys: Set<String> = emptySet()

    private var session: Session? = null
    private var installRequested = false
    private var permissionAsked = false
    private var configured = false
    private var configuring = false
    private var resumed = false
    @Volatile private var sessionRunning = false

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (!granted) setStatus("برای استفاده از واقعیت افزوده، مجوز دوربین لازم است.\nاز تنظیمات گوشی مجوز را فعال کنید.")
        }

    private val background = BackgroundRenderer()
    private val modelRenderer = ModelRenderer()
    private val videoRenderer = VideoRenderer()
    private lateinit var modelLoader: ModelLoader

    @Volatile private var items: Map<String, ItemRef> = emptyMap()
    @Volatile private var idleMessage = ""
    private val videos = HashMap<String, VideoOverlay>()

    @Volatile private var viewportChanged = false
    private var viewportWidth = 0
    private var viewportHeight = 0
    private var lastRotation = -1

    private val projMatrix = FloatArray(16)
    private val viewMatrix = FloatArray(16)
    private val vpMatrix = FloatArray(16)
    private val poseMatrix = FloatArray(16)
    private var lastStatus = ""

    // ---------------------------------------------------------------- lifecycle

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        modelLoader = ModelLoader(applicationContext)

        setContentView(R.layout.activity_ar)
        glView = findViewById(R.id.glView)
        statusView = findViewById(R.id.statusView)
        statusView.text = "در حال راه‌اندازی..."
        scanFrame = findViewById(R.id.scanFrame)
        muteBtn = findViewById(R.id.muteBtn)

        glView.setEGLContextClientVersion(2)
        glView.setEGLConfigChooser(8, 8, 8, 8, 16, 0)
        glView.setRenderer(this)
        glView.renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY

        findViewById<ImageButton>(R.id.backBtn).setOnClickListener { finish() }
        findViewById<ImageButton>(R.id.captureBtn).setOnClickListener { captureRequested = true }
        muteBtn.setOnClickListener {
            muted = !muted
            muteBtn.setImageResource(if (muted) R.drawable.ic_volume_off else R.drawable.ic_volume_on)
            videos.values.forEach { it.setMuted(muted) }
        }

        // لمس: یک ضربه = توقف/پخش ویدیو، کشیدن = چرخاندن مدل، دو انگشت = بزرگ/کوچک
        val scaleDetector = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(d: ScaleGestureDetector): Boolean {
                userScale = (userScale * d.scaleFactor).coerceIn(0.4f, 3f)
                lastTouchMs = SystemClock.uptimeMillis()
                return true
            }
        })
        val gestures = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true
            override fun onSingleTapUp(e: MotionEvent): Boolean {
                videosPaused = !videosPaused
                return true
            }
            override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
                if (!scaleDetector.isInProgress) {
                    userAngle -= dx * 0.4f
                    lastTouchMs = SystemClock.uptimeMillis()
                }
                return true
            }
        })
        glView.setOnTouchListener { _, ev ->
            scaleDetector.onTouchEvent(ev)
            gestures.onTouchEvent(ev)
            true
        }
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        startAr()
    }

    override fun onPause() {
        super.onPause()
        resumed = false
        if (sessionRunning) {
            glView.onPause()
            sessionRunning = false
            session?.pause()
        }
    }

    override fun onDestroy() {
        modelLoader.shutdown()
        videos.values.forEach { it.release() }
        videos.clear()
        session?.close()
        session = null
        super.onDestroy()
    }

    // ---------------------------------------------------------------- session

    private fun startAr() {
        if (!resumed || sessionRunning) return
        val s = session ?: createSession() ?: return
        if (!configured) {
            configureAsync(s)
            return
        }
        try {
            s.resume()
        } catch (e: CameraNotAvailableException) {
            setStatus("دوربین در دسترس نیست. برنامه‌های دیگر را ببندید و دوباره امتحان کنید.")
            return
        } catch (e: Exception) {
            setStatus("خطا در شروع ARCore: ${e.message}")
            return
        }
        sessionRunning = true
        viewportChanged = true
        glView.onResume()
    }

    private fun createSession(): Session? {
        try {
            when (ArCoreApk.getInstance().requestInstall(this, !installRequested)) {
                ArCoreApk.InstallStatus.INSTALL_REQUESTED -> {
                    installRequested = true
                    return null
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
                return null
            }
            val s = Session(this)
            session = s
            return s
        } catch (e: UnavailableDeviceNotCompatibleException) {
            setStatus("این دستگاه از ARCore پشتیبانی نمی‌کند.")
        } catch (e: UnavailableUserDeclinedInstallationException) {
            setStatus("برای اجرای برنامه باید «Google Play Services for AR» نصب شود.")
        } catch (e: UnavailableException) {
            setStatus("ARCore در دسترس نیست: ${e.message}")
        } catch (e: Exception) {
            setStatus("خطا: ${e.message}")
        }
        return null
    }

    /** ساخت پایگاه‌دادهٔ تصاویر کمی طول می‌کشد؛ در ترد پس‌زمینه انجام می‌شود. */
    private fun configureAsync(s: Session) {
        if (configuring) return
        configuring = true
        setStatus("در حال آماده‌سازی الگوها...")
        Thread {
            try {
                val (db, report) = buildDatabase(s)
                val config = Config(s)
                config.setUpdateMode(Config.UpdateMode.LATEST_CAMERA_IMAGE)
                config.setFocusMode(Config.FocusMode.AUTO)
                config.setPlaneFindingMode(Config.PlaneFindingMode.DISABLED)
                config.setLightEstimationMode(Config.LightEstimationMode.DISABLED)
                config.setAugmentedImageDatabase(db)
                s.configure(config)
                idleMessage = report
                runOnUiThread {
                    configuring = false
                    configured = true
                    setStatus(report)
                    startAr()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    configuring = false
                    setStatus("خطا در آماده‌سازی الگوها: ${e.message}")
                }
            }
        }.start()
    }

    private fun decodeScaled(path: String, maxSide: Int): Bitmap? {
        val bmp = BitmapFactory.decodeFile(path) ?: return null
        val m = max(bmp.width, bmp.height)
        if (m <= maxSide) return bmp
        val f = maxSide.toFloat() / m
        return Bitmap.createScaledBitmap(bmp, (bmp.width * f).toInt(), (bmp.height * f).toInt(), true)
    }

    private fun rotate(src: Bitmap, degrees: Float): Bitmap {
        val m = android.graphics.Matrix().apply { postRotate(degrees) }
        return Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
    }

    private fun buildDatabase(s: Session): Pair<AugmentedImageDatabase, String> {
        val db = AugmentedImageDatabase(s)
        val map = HashMap<String, ItemRef>()
        val problems = ArrayList<String>()

        for (pack in PackStore.list(this)) {
            for (item in pack.items) {
                val key = "${pack.code}/${item.id}"
                try {
                    val bmp0 = decodeScaled(item.imagePath, 1024)
                        ?: throw IllegalStateException("تصویر خوانده نشد")
                    var added = 0
                    var lastErr: Exception? = null
                    for (k in 0..3) {
                        val bmp = if (k == 0) bmp0 else rotate(bmp0, 90f * k)
                        val odd = k % 2 == 1
                        val widthM = if (item.widthCm > 0f) {
                            (if (odd) item.widthCm * bmp0.height / bmp0.width else item.widthCm) / 100f
                        } else 0f
                        try {
                            if (widthM > 0f) db.addImage("$key#$k", bmp, widthM)
                            else db.addImage("$key#$k", bmp)
                            added++
                        } catch (e: Exception) {
                            lastErr = e
                        }
                    }
                    if (added == 0) throw lastErr ?: IllegalStateException("نامعتبر")
                    map[key] = ItemRef(item.title, item.type, item.contentUrl)
                } catch (e: Exception) {
                    problems.add("• ${pack.title} / ${item.title}: کیفیت تصویر الگو کافی نیست")
                }
            }
        }
        items = map

        val sb = StringBuilder()
        if (map.isEmpty()) sb.append("هیچ الگوی معتبری آماده نشد.")
        else sb.append("${map.size} الگو آماده است.\nدوربین را روی صفحهٔ کتاب بگیرید.")
        if (problems.isNotEmpty()) sb.append("\n\n").append(problems.joinToString("\n"))
        return Pair(db, sb.toString())
    }

    // ---------------------------------------------------------------- GL renderer

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        videos.values.forEach { it.release() }
        videos.clear()
        background.init()
        modelRenderer.init()
        videoRenderer.init()
        lastRotation = -1
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES20.glViewport(0, 0, width, height)
        viewportWidth = width
        viewportHeight = height
        viewportChanged = true
    }

    private fun currentRotation(): Int = try {
        display?.rotation ?: 0
    } catch (e: Exception) {
        0
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        val s = session ?: return
        if (!sessionRunning) return

        // هر فریم چرخش صفحه را بررسی می‌کنیم تا هندسهٔ ARCore همیشه درست باشد
        val rotation = currentRotation()
        if (viewportChanged || rotation != lastRotation) {
            if (viewportWidth > 0 && viewportHeight > 0) {
                s.setDisplayGeometry(rotation, viewportWidth, viewportHeight)
                lastRotation = rotation
                viewportChanged = false
            }
        }
        s.setCameraTextureName(background.textureId)

        val frame = try {
            s.update()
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

        val nowMs = SystemClock.uptimeMillis()
        val dt = if (lastFrameMs == 0L) 0L else min(nowMs - lastFrameMs, 100L)
        lastFrameMs = nowMs
        if (nowMs - lastTouchMs > 2500L) autoAngle += dt * 0.06f   // چرخش خودکار؛ هنگام لمس متوقف می‌شود
        val angle = autoAngle + userAngle
        val drawn = HashSet<String>()
        val titles = ArrayList<String>()
        val notes = ArrayList<String>()

        for (img in s.getAllTrackables(AugmentedImage::class.java)) {
            if (img.trackingState != TrackingState.TRACKING) continue
            if (img.trackingMethod != AugmentedImage.TrackingMethod.FULL_TRACKING) continue

            val name = img.name
            val h = name.lastIndexOf('#')
            if (h < 0) continue
            val key = name.substring(0, h)
            val k = name.substring(h + 1).toIntOrNull() ?: continue
            val ref = items[key] ?: continue
            if (!drawn.add(key)) continue
            titles.add(ref.title)

            // تبدیل دستگاه مختصات تصویر چرخانده‌شده به دستگاه مختصات تصویر اصلی
            img.centerPose.toMatrix(poseMatrix, 0)
            Matrix.rotateM(poseMatrix, 0, -90f * k, 0f, 1f, 0f)
            val odd = k % 2 == 1
            val ex = if (odd) img.extentZ else img.extentX
            val ez = if (odd) img.extentX else img.extentZ

            when (ref.type) {
                "model" -> {
                    val mesh = modelLoader.get(ref.content)
                    if (mesh != null) {
                        modelRenderer.draw(mesh, vpMatrix, poseMatrix, min(ex, ez) * 0.8f * userScale, angle)
                    } else if (modelLoader.isFailed(ref.content)) {
                        notes.add("دریافت مدل از اینترنت ناموفق بود. اتصال را بررسی کنید.")
                    } else {
                        notes.add("در حال دریافت مدل از اینترنت...")
                    }
                }
                "video" -> {
                    val video = videos.getOrPut(key) { VideoOverlay(ref.content).also { it.init(); it.setMuted(muted) } }
                    video.setPlaying(!videosPaused)
                    video.updateTexture()
                    if (video.hasFrame) {
                        videoRenderer.draw(video, vpMatrix, poseMatrix, ex, ez)
                        if (videosPaused) notes.add("⏸ ویدیو متوقف شد — برای ادامه صفحه را لمس کنید")
                    } else if (video.error) {
                        notes.add("دریافت ویدیو از اینترنت ناموفق بود. اتصال را بررسی کنید.")
                    } else {
                        notes.add("در حال بارگیری ویدیو از اینترنت...")
                    }
                }
            }
        }

        for ((name, video) in videos) {
            if (name !in drawn) video.setPlaying(false)
        }

        val text = if (titles.isEmpty()) idleMessage
        else "✔ " + titles.joinToString("، ") + if (notes.isNotEmpty()) "\n" + notes.distinct().joinToString("\n") else ""
        if (text != lastStatus) {
            lastStatus = text
            setStatus(text)
        }

        // بازخورد شناسایی: لرزش کوتاه + محو شدن قاب راهنما
        val detected = drawn.isNotEmpty()
        if (drawn.any { it !in lastDrawnKeys }) {
            runOnUiThread { glView.performHapticFeedback(HapticFeedbackConstants.CONFIRM) }
        }
        lastDrawnKeys = drawn
        if (detected != lastDetected) {
            lastDetected = detected
            runOnUiThread { scanFrame.animate().alpha(if (detected) 0f else 1f).setDuration(300).start() }
        }

        if (captureRequested) {
            captureRequested = false
            captureFrame()
        }
    }

    /** تصویر صحنه (دوربین + محتوای AR) را در گالری ذخیره می‌کند. */
    private fun captureFrame() {
        val w = viewportWidth
        val h = viewportHeight
        if (w <= 0 || h <= 0) return
        val buf = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
        GLES20.glReadPixels(0, 0, w, h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buf)
        Thread {
            try {
                val raw = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                buf.rewind()
                raw.copyPixelsFromBuffer(buf)
                val flip = android.graphics.Matrix().apply { postScale(1f, -1f) }
                val bmp = Bitmap.createBitmap(raw, 0, 0, w, h, flip, false)
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, "ARBook_${System.currentTimeMillis()}.jpg")
                    put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/ARBook")
                }
                val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("no uri")
                contentResolver.openOutputStream(uri)?.use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
                runOnUiThread { Toast.makeText(this, "تصویر در گالری ذخیره شد", Toast.LENGTH_SHORT).show() }
            } catch (e: Exception) {
                runOnUiThread { Toast.makeText(this, "ذخیرهٔ تصویر ناموفق بود", Toast.LENGTH_SHORT).show() }
            }
        }.start()
    }

    private fun setStatus(msg: String) {
        runOnUiThread { statusView.text = msg }
    }
}
