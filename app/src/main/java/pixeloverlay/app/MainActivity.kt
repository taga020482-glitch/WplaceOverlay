package pixeloverlay.app

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Base64
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.PrintWriter
import java.io.StringWriter
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.abs

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        Thread.setDefaultUncaughtExceptionHandler { _, throwable ->
            val sw = StringWriter()
            throwable.printStackTrace(PrintWriter(sw))
            val errLog = sw.toString()
            runOnUiThread {
                val tv = TextView(this)
                tv.text = "ОШИБКА:\n\n" + errLog
                tv.setTextColor(Color.RED)
                tv.textSize = 11f
                tv.setPadding(24, 24, 24, 24)
                val scroll = ScrollView(this)
                scroll.setBackgroundColor(Color.BLACK)
                scroll.addView(tv)
                setContentView(scroll)
            }
        }

        super.onCreate(savedInstanceState)

        val layout = LinearLayout(this)
        layout.orientation = LinearLayout.VERTICAL
        layout.gravity = Gravity.CENTER
        layout.setPadding(48, 48, 48, 48)
        layout.setBackgroundColor(0xFF080B12.toInt())

        val title = TextView(this)
        title.text = "AI AUTO DRAW V3 // PRO PORTRAIT"
        title.textSize = 18f
        title.setTextColor(0xFF00FF88.toInt())
        title.setPadding(0, 0, 0, 24)

        val btnAcc = Button(this)
        btnAcc.text = "1. Включить службу рисования"
        btnAcc.setOnClickListener {
            Toast.makeText(this, "Найди 'AI Auto Draw' и включи!", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        val btnOverlay = Button(this)
        btnOverlay.text = "2. Разрешить пульт поверх окон"
        btnOverlay.setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + packageName)))
            } else {
                Toast.makeText(this, "Уже разрешено!", Toast.LENGTH_SHORT).show()
            }
        }

        val btnPhoto = Button(this)
        btnPhoto.text = "3. Выбрать фото из галереи"
        btnPhoto.setOnClickListener {
            val i = Intent(Intent.ACTION_GET_CONTENT)
            i.type = "image/*"
            i.addCategory(Intent.CATEGORY_OPENABLE)
            @Suppress("DEPRECATION")
            startActivityForResult(i, 808)
        }

        val btnLaunch = Button(this)
        btnLaunch.text = "4. Вывести пульт на экран"
        btnLaunch.setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "Сначала нажми кнопку 2!", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val srv = DrawAccessibilityService.instance
            if (srv == null) {
                Toast.makeText(this, "Сначала включи службу в кнопке 1!", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            srv.showDrawPanel()
            moveTaskToBack(true)
        }

        layout.addView(title)
        layout.addView(btnAcc)
        layout.addView(btnOverlay)
        layout.addView(btnPhoto)
        layout.addView(btnLaunch)
        setContentView(layout)
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 808 && resultCode == RESULT_OK && data != null) {
            val uri = data.data ?: return
            Thread {
                try {
                    val optsBounds = BitmapFactory.Options()
                    optsBounds.inJustDecodeBounds = true
                    val s1 = contentResolver.openInputStream(uri)
                    if (s1 != null) {
                        BitmapFactory.decodeStream(s1, null, optsBounds)
                        s1.close()
                    }

                    var sample = 1
                    while (optsBounds.outWidth / sample > 800 || optsBounds.outHeight / sample > 800) {
                        sample *= 2
                    }

                    val opts = BitmapFactory.Options()
                    opts.inSampleSize = sample
                    val s2 = contentResolver.openInputStream(uri)
                    val bmp = if (s2 != null) BitmapFactory.decodeStream(s2, null, opts) else null
                    s2?.close()

                    if (bmp != null) {
                        val outFile = File(cacheDir, "selected_art.png")
                        val fos = FileOutputStream(outFile)
                        bmp.compress(Bitmap.CompressFormat.PNG, 95, fos)
                        fos.close()
                        bmp.recycle()
                        runOnUiThread {
                            Toast.makeText(this, "Фото загружено! Жми кнопку 4", Toast.LENGTH_LONG).show()
                        }
                    }
                } catch (e: Exception) {
                    runOnUiThread {
                        Toast.makeText(this, "Ошибка фото: " + e.message, Toast.LENGTH_LONG).show()
                    }
                }
            }.start()
        }
    }
} class DrawAccessibilityService : AccessibilityService() {
    companion object {
        var instance: DrawAccessibilityService? = null
    }

    private var wm: WindowManager? = null
    private var panelView: LinearLayout? = null
    private var targetView: TextView? = null
    private val handler = Handler(Looper.getMainLooper())
    private var isDrawing = false

    private var drawMode = 0
    private var detailLevel = 1
    private var speedLevel = 1
    private var useAutoColor = false

    private var palX1 = 0f; private var palY1 = 0f
    private var palX2 = 0f; private var palY2 = 0f
    private var lastColorIdx = -1

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() { isDrawing = false }

    override fun onDestroy() {
        super.onDestroy()
        isDrawing = false
        instance = null
        panelView?.let { try { wm?.removeView(it) } catch (e: Exception) {} }
        targetView?.let { try { wm?.removeView(it) } catch (e: Exception) {} }
    }

    private fun startPaletteCalibration(btnColor: Button) {
        val wManager = wm ?: return
        if (targetView != null) return
        val flag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val dm = resources.displayMetrics
        val p = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            flag,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        )
        p.gravity = Gravity.TOP or Gravity.START
        p.x = (dm.widthPixels * 0.35).toInt()
        p.y = (dm.heightPixels * 0.65).toInt()

        val marker = TextView(this)
        marker.text = "[🎯1: Наведи на верх палитры и нажми]"
        marker.textSize = 12f
        marker.setTextColor(Color.BLACK)
        marker.setBackgroundColor(0xFF00FF88.toInt())
        marker.setPadding(16, 12, 16, 12)
        targetView = marker

        var step = 1
        var ix = 0; var iy = 0; var tx = 0f; var ty = 0f
        var moved = false

        marker.setOnTouchListener { _, e ->
            if (e.action == MotionEvent.ACTION_DOWN) {
                ix = p.x; iy = p.y; tx = e.rawX; ty = e.rawY; moved = false; true
            } else if (e.action == MotionEvent.ACTION_MOVE) {
                if (abs(e.rawX - tx) > 8 || abs(e.rawY - ty) > 8) moved = true
                p.x = ix + (e.rawX - tx).toInt()
                p.y = iy + (e.rawY - ty).toInt()
                wManager.updateViewLayout(marker, p)
                true
            } else if (e.action == MotionEvent.ACTION_UP) {
                if (!moved) {
                    if (step == 1) {
                        palX1 = p.x + 20f
                        palY1 = p.y + 20f
                        step = 2
                        marker.text = "[🎯2: Наведи на низ/край палитры и нажми]"
                        marker.setBackgroundColor(0xFF00F0FF.toInt())
                    } else {
                        palX2 = p.x + 20f
                        palY2 = p.y + 20f
                        useAutoColor = true
                        btnColor.text = "Цвет:ВКЛ"
                        try { wManager.removeView(marker) } catch (ex: Exception) {}
                        targetView = null
                        Toast.makeText(this, "Палитра настроена!", Toast.LENGTH_SHORT).show()
                    }
                }
                true
            } else false
        }
        wManager.addView(marker, p)
    } fun showDrawPanel() {
        if (panelView != null) return
        val wManager = wm ?: return
        val flag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            (resources.displayMetrics.widthPixels * 0.94).toInt(),
            WindowManager.LayoutParams.WRAP_CONTENT,
            flag,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        )
        params.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        params.y = 75

        val bg = GradientDrawable()
        bg.setColor(0xEB0B0F1A.toInt())
        bg.cornerRadius = 24f
        bg.setStroke(3, 0xFF00FF88.toInt())

        val container = LinearLayout(this)
        container.orientation = LinearLayout.VERTICAL
        container.background = bg
        container.setPadding(18, 12, 18, 12)

        val header = LinearLayout(this)
        header.orientation = LinearLayout.HORIZONTAL
        header.gravity = Gravity.CENTER_VERTICAL

        val title = TextView(this)
        title.text = "AI ARTIST V3 (перетащи)"
        title.textSize = 12f
        title.setTextColor(0xFF00FF88.toInt())
        title.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)

        var minimized = false
        val body = LinearLayout(this)
        body.orientation = LinearLayout.VERTICAL

        val btnMin = Button(this)
        btnMin.text = "-"
        btnMin.setOnClickListener {
            minimized = !minimized
            body.visibility = if (minimized) View.GONE else View.VISIBLE
            btnMin.text = if (minimized) "+" else "-"
        }

        header.addView(title)
        header.addView(btnMin)

        var ix = 0; var iy = 0; var tx = 0f; var ty = 0f
        header.setOnTouchListener { _, e ->
            if (e.action == MotionEvent.ACTION_DOWN) {
                ix = params.x; iy = params.y; tx = e.rawX; ty = e.rawY; true
            } else if (e.action == MotionEvent.ACTION_MOVE) {
                params.x = ix + (e.rawX - tx).toInt()
                params.y = iy + (e.rawY - ty).toInt()
                wManager.updateViewLayout(container, params)
                true
            } else false
        }

        val optRow = LinearLayout(this)
        optRow.orientation = LinearLayout.HORIZONTAL

        val btnMode = Button(this)
        btnMode.text = "Копия"
        btnMode.textSize = 10f
        btnMode.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        btnMode.setOnClickListener {
            drawMode = (drawMode + 1) % 2
            btnMode.text = if (drawMode == 0) "Копия" else "Блоки"
        }

        val btnDetail = Button(this)
        btnDetail.text = "Дет:Выс"
        btnDetail.textSize = 10f
        btnDetail.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        btnDetail.setOnClickListener {
            detailLevel = (detailLevel + 1) % 3
            btnDetail.text = if (detailLevel == 0) "Дет:Ср" else if (detailLevel == 1) "Дет:Выс" else "Дет:Макс"
        }

        val btnSpeed = Button(this)
        btnSpeed.text = "Скор:2x"
        btnSpeed.textSize = 10f
        btnSpeed.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        btnSpeed.setOnClickListener {
            speedLevel = (speedLevel + 1) % 3
            btnSpeed.text = if (speedLevel == 0) "Скор:1x" else if (speedLevel == 1) "Скор:2x" else "Турбо"
        }

        val btnColor = Button(this)
        btnColor.text = "Цвет:ВЫКЛ"
        btnColor.textSize = 10f
        btnColor.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        btnColor.setOnClickListener {
            if (!useAutoColor) {
                Toast.makeText(this, "Открой палитру цветов и укажи 2 края!", Toast.LENGTH_LONG).show()
                startPaletteCalibration(btnColor)
            } else {
                useAutoColor = false
                btnColor.text = "Цвет:ВЫКЛ"
            }
        }

        optRow.addView(btnMode)
        optRow.addView(btnDetail)
        optRow.addView(btnSpeed)
        optRow.addView(btnColor)

        val input = EditText(this)
        input.hint = "Промпт (если без фото)..."
        input.setHintTextColor(0xFF778899.toInt())
        input.setTextColor(Color.WHITE)
        input.textSize = 12f

        val btnRow = LinearLayout(this)
        btnRow.orientation = LinearLayout.HORIZONTAL

        val btnPhotoDraw = Button(this)
        btnPhotoDraw.text = "По фото"
        btnPhotoDraw.textSize = 11f
        btnPhotoDraw.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        btnPhotoDraw.setOnClickListener {
            val file = File(cacheDir, "selected_art.png")
            if (!file.exists()) {
                Toast.makeText(this, "Сначала выбери фото в кнопке 3!", Toast.LENGTH_SHORT).show()
            } else if (!isDrawing) {
                isDrawing = true
                lastColorIdx = -1
                minimized = true
                body.visibility = View.GONE
                btnMin.text = "+"
                title.text = "AI: Авто-контраст и поиск черт..."
                processPhotoAndDraw(file, title)
            }
        }

        val btnAiDraw = Button(this)
        btnAiDraw.text = "Промпт"
        btnAiDraw.textSize = 11f
        btnAiDraw.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        btnAiDraw.setOnClickListener {
            val prompt = input.text.toString().trim()
            if (prompt.isEmpty()) {
                Toast.makeText(this, "Впиши текст промпта!", Toast.LENGTH_SHORT).show()
            } else if (!isDrawing) {
                isDrawing = true
                lastColorIdx = -1
                minimized = true
                body.visibility = View.GONE
                btnMin.text = "+"
                title.text = "AI: Генерация линий..."
                generateAndDraw(prompt, title)
            }
        }

        val btnStop = Button(this)
        btnStop.text = "Стоп"
        btnStop.textSize = 11f
        btnStop.setOnClickListener {
            isDrawing = false
            title.text = "AI ARTIST (стоп)"
        }

        val btnClose = Button(this)
        btnClose.text = "X"
        btnClose.textSize = 11f
        btnClose.setOnClickListener {
            isDrawing = false
            try { wManager.removeView(container) } catch (e: Exception) {}
            try { targetView?.let { wManager.removeView(it) } } catch (e: Exception) {}
            panelView = null
            targetView = null
        }

        btnRow.addView(btnPhotoDraw)
        btnRow.addView(btnAiDraw)
        btnRow.addView(btnStop)
        btnRow.addView(btnClose)

        body.addView(optRow)
        body.addView(input)
        body.addView(btnRow)

        container.addView(header)
        container.addView(body)
        wManager.addView(container, params)
        panelView = container
    } private fun classifyPixelColor(pixel: Int): Int {
        val r = Color.red(pixel)
        val g = Color.green(pixel)
        val b = Color.blue(pixel)
        val hsv = FloatArray(3)
        Color.RGBToHSV(r, g, b, hsv)
        val hue = hsv[0]
        val sat = hsv[1]
        val valB = hsv[2]

        if (valB < 0.28f) return 0
        if (sat < 0.22f) return 1
        if (hue < 35f || hue >= 330f) return 2
        if (hue < 85f) return 3
        if (hue < 175f) return 4
        return 5
    }

    private fun processPhotoAndDraw(file: File, titleView: TextView) {
        Thread {
            try {
                val src = BitmapFactory.decodeFile(file.absolutePath) ?: return@Thread
                val maxSide = if (detailLevel == 0) 130 else if (detailLevel == 1) 190 else 250
                val isTall = src.height >= src.width
                val grid = if (isTall) (maxSide * (src.width.toFloat() / src.height.toFloat())).toInt().coerceAtLeast(70) else maxSide
                val rows = if (isTall) maxSide else (maxSide * (src.height.toFloat() / src.width.toFloat())).toInt().coerceAtLeast(70)

                val scaled = Bitmap.createScaledBitmap(src, grid, rows, true)
                src.recycle()

                val pixels = Array(rows) { y -> IntArray(grid) { x -> scaled.getPixel(x, y) } }
                val rawGray = Array(rows) { y ->
                    IntArray(grid) { x ->
                        val c = pixels[y][x]
                        (Color.red(c) * 30 + Color.green(c) * 59 + Color.blue(c) * 11) / 100
                    }
                }
                scaled.recycle()

                var minLum = 255
                var maxLum = 0
                for (y in 0 until rows) {
                    for (x in 0 until grid) {
                        val v = rawGray[y][x]
                        if (v < minLum) minLum = v
                        if (v > maxLum) maxLum = v
                    }
                }
                val span = (maxLum - minLum).coerceAtLeast(1)

                val normGray = Array(rows) { y ->
                    IntArray(grid) { x ->
                        ((rawGray[y][x] - minLum) * 255) / span
                    }
                }

                val gray = Array(rows) { y ->
                    IntArray(grid) { x ->
                        if (y == 0 || y == rows - 1 || x == 0 || x == grid - 1) normGray[y][x]
                        else (normGray[y - 1][x] + normGray[y + 1][x] + normGray[y][x - 1] + normGray[y][x + 1] + normGray[y][x] * 2) / 6
                    }
                }

                val colorBuckets = Array(6) { JSONArray() }

                if (drawMode == 1) {
                    val step = if (detailLevel == 2) 2 else 3
                    var y = 1
                    while (y < rows - 1) {
                        var x = 1
                        while (x < grid - 1) {
                            if (gray[y][x] < 210) {
                                val cIdx = classifyPixelColor(pixels[y][x])
                                val startX = x
                                while (x < grid - 1 && gray[y][x] < 210 && classifyPixelColor(pixels[y][x]) == cIdx) {
                                    x += step
                                }
                                val endX = (x - step).coerceAtLeast(startX)
                                val blockStroke = JSONArray()
                                val p1 = JSONArray(); p1.put(startX.toDouble() / grid); p1.put(y.toDouble() / rows)
                                val p2 = JSONArray(); p2.put((endX + 0.5) / grid); p2.put(y.toDouble() / rows)
                                blockStroke.put(p1)
                                blockStroke.put(p2)
                                colorBuckets[cIdx].put(blockStroke)
                            } else {
                                x += step
                            }
                        }
                        y += step
                    }
                } else {
                    val gradMap = Array(rows) { IntArray(grid) }
                    for (y in 1 until rows - 1) {
                        for (x in 1 until grid - 1) {
                            val gx = -gray[y - 1][x - 1] + gray[y - 1][x + 1] - 2 * gray[y][x - 1] + 2 * gray[y][x + 1] - gray[y + 1][x - 1] + gray[y + 1][x + 1]
                            val gy = -gray[y - 1][x - 1] - 2 * gray[y - 1][x] - gray[y - 1][x + 1] + gray[y + 1][x - 1] + 2 * gray[y + 1][x] + gray[y + 1][x + 1]
                            gradMap[y][x] = abs(gx) + abs(gy)
                        }
                    }

                    var thresh = if (detailLevel == 2) 48 else if (detailLevel == 1) 68 else 90
                    var edge = Array(rows) { BooleanArray(grid) }
                    for (attempt in 0..4) {
                        edge = Array(rows) { BooleanArray(grid) }
                        var countPts = 0
                        for (y in 1 until rows - 1) {
                            for (x in 1 until grid - 1) {
                                if (gradMap[y][x] > thresh) {
                                    edge[y][x] = true
                                    countPts++
                                }
                            }
                        }
                        if (countPts >= (grid * rows) / 14 || thresh <= 18) break
                        thresh = (thresh * 0.72).toInt()
                    }

                    val visited = Array(rows) { BooleanArray(grid) }
                    val dirs = arrayOf(
                        intArrayOf(1, 1), intArrayOf(-1, 1), intArrayOf(0, 1), intArrayOf(1, 0),
                        intArrayOf(-1, 0), intArrayOf(-1, -1), intArrayOf(0, -1), intArrayOf(1, -1)
                    )

                    for (y in 1 until rows - 1) {
                        for (x in 1 until grid - 1) {
                            if (edge[y][x] && !visited[y][x]) {
                                val cIdx = classifyPixelColor(pixels[y][x])
                                val line = JSONArray()
                                var cx = x; var cy = y
                                while (true) {
                                    visited[cy][cx] = true
                                    val pt = JSONArray()
                                    pt.put(cx.toDouble() / grid.toDouble())
                                    pt.put(cy.toDouble() / rows.toDouble())
                                    line.put(pt)

                                    var found = false
                                    for (d in dirs) {
                                        val nx = cx + d[0]; val ny = cy + d[1]
                                        if (nx in 1 until grid - 1 && ny in 1 until rows - 1 && edge[ny][nx] && !visited[ny][nx]) {
                                            cx = nx; cy = ny; found = true; break
                                        }
                                    }
                                    if (!found || line.length() >= 80) break
                                }
                                if (line.length() >= 2) colorBuckets[cIdx].put(line)
                            }
                        }
                    }
                }

                val coloredStrokes = JSONArray()
                for (c in 0..5) {
                    val bucket = colorBuckets[c]
                    for (i in 0 until bucket.length()) {
                        val obj = JSONObject()
                        obj.put("c", c)
                        obj.put("pts", bucket.getJSONArray(i))
                        coloredStrokes.put(obj)
                    }
                }

                val aspect = grid.toFloat() / rows.toFloat()
                executeColoredStrokes(coloredStrokes, 0, titleView, aspect)
            } catch (e: Exception) {
                handler.post {
                    isDrawing = false
                    titleView.text = "AI: Ошибка обработки"
                }
            }
        }.start()
    } private fun generateAndDraw(prompt: String, titleView: TextView) {
        Thread {
            try {
                val apiUrl = String(Base64.decode("aHR0cHM6Ly9nZW4ucG9sbGluYXRpb25zLmFpL3YxL2NoYXQvY29tcGxldGlvbnM=", Base64.DEFAULT))
                val key = "sk_qwKV6FlQMuxpw187l4w9dZsXyCjCezyA"
                val sys = "Ты художник-иллюстратор. Разбей рисунок '" + prompt + "' на 25-35 плавных векторных штрихов в координатах от 0.15 до 0.85. " +
                    "Верни ТОЛЬКО JSON-массив штрихов без markdown: " +
                    "[[[x1,y1],[x2,y2],[x3,y3]], [[x1,y1],[x2,y2]]]."

                val body = JSONObject()
                body.put("model", "openai-fast")
                body.put("reasoning_effort", "none")
                body.put("max_tokens", 1500)
                val msgs = JSONArray()
                val m1 = JSONObject(); m1.put("role", "system"); m1.put("content", sys); msgs.put(m1)
                val m2 = JSONObject(); m2.put("role", "user"); m2.put("content", "Нарисуй: " + prompt); msgs.put(m2)
                body.put("messages", msgs)

                val conn = URL(apiUrl).openConnection() as HttpURLConnection
                conn.requestMethod = "POST"
                conn.setRequestProperty("Authorization", "Bearer " + key)
                conn.setRequestProperty("Content-Type", "application/json")
                conn.doOutput = true
                conn.connectTimeout = 15000
                conn.readTimeout = 20000

                val out = conn.outputStream
                out.write(body.toString().toByteArray())
                out.close()

                val respStr = conn.inputStream.bufferedReader().readText()
                val content = JSONObject(respStr).getJSONArray("choices").getJSONObject(0)
                    .getJSONObject("message").getString("content")
                    .replace("```json", "").replace("```", "").trim()

                val rawStrokes = JSONArray(content)
                val coloredStrokes = JSONArray()
                for (i in 0 until rawStrokes.length()) {
                    val obj = JSONObject()
                    obj.put("c", i % 6)
                    obj.put("pts", rawStrokes.getJSONArray(i))
                    coloredStrokes.put(obj)
                }
                executeColoredStrokes(coloredStrokes, 0, titleView, 1.0f)
            } catch (e: Exception) {
                handler.post {
                    isDrawing = false
                    titleView.text = "AI: Ошибка генерации"
                }
            }
        }.start()
    }

    private fun tapPaletteColor(colorIdx: Int, onDone: () -> Unit) {
        val t = (colorIdx.coerceIn(0, 5)) / 5.0f
        val px = palX1 + (palX2 - palX1) * t
        val py = palY1 + (palY2 - palY1) * t
        val path = Path()
        path.moveTo(px, py)
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 50L))
            .build()
        dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                handler.postDelayed(onDone, 90L)
            }
            override fun onCancelled(gestureDescription: GestureDescription?) {
                handler.postDelayed(onDone, 90L)
            }
        }, null)
    }

    private fun executeColoredStrokes(strokes: JSONArray, startIndex: Int, titleView: TextView, aspect: Float) {
        var index = startIndex

        fun stepNext() {
            if (!isDrawing || index >= strokes.length()) {
                handler.post {
                    isDrawing = false
                    titleView.text = "AI: Готово (" + strokes.length() + " лин.)!"
                }
                return
            }

            val item = strokes.optJSONObject(index)
            if (item == null) {
                index++
                handler.post { stepNext() }
                return
            }

            val cIdx = item.optInt("c", 0)
            if (useAutoColor && cIdx != lastColorIdx) {
                lastColorIdx = cIdx
                handler.post {
                    titleView.text = "AI: Меняю цвет (#" + (cIdx + 1) + ")..."
                    tapPaletteColor(cIdx) {
                        stepNext()
                    }
                }
                return
            }

            val pts = item.optJSONArray("pts")
            if (pts == null || pts.length() < 2) {
                index++
                handler.post { stepNext() }
                return
            }

            val dm = resources.displayMetrics
            val w = dm.widthPixels.toFloat()
            val h = dm.heightPixels.toFloat()

            val maxW = w * 0.76f
            val maxH = h * 0.46f
            val drawW: Float
            val drawH: Float
            if (aspect >= 1f) {
                drawW = maxW
                drawH = (maxW / aspect).coerceAtMost(maxH)
            } else {
                drawH = maxH
                drawW = (maxH * aspect).coerceAtMost(maxW)
            }
            val offsetX = (w - drawW) * 0.5f
            val offsetY = (h - drawH) * 0.48f

            val path = Path()
            var valid = 0
            for (i in 0 until pts.length()) {
                val pt = pts.optJSONArray(i) ?: continue
                val nx = pt.optDouble(0, 0.5).toFloat().coerceIn(0.02f, 0.98f)
                val ny = pt.optDouble(1, 0.5).toFloat().coerceIn(0.02f, 0.98f)
                val sx = offsetX + nx * drawW
                val sy = offsetY + ny * drawH
                if (valid == 0) path.moveTo(sx, sy) else path.lineTo(sx, sy)
                valid++
            }

            if (valid < 2) {
                index++
                handler.post { stepNext() }
                return
            }

            val baseMs = if (speedLevel == 0) 20L else if (speedLevel == 1) 9L else 4L
            val pauseMs = if (speedLevel == 0) 25L else if (speedLevel == 1) 10L else 3L
            val dur = (valid * baseMs).coerceIn(20L, 360L)
            val strokeDesc = GestureDescription.StrokeDescription(path, 0, dur)
            val gesture = GestureDescription.Builder().addStroke(strokeDesc).build()

            val currentNum = index + 1
            index++

            handler.post {
                titleView.text = "AI: Линия " + currentNum + "/" + strokes.length()
                dispatchGesture(gesture, object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        handler.postDelayed({ stepNext() }, pauseMs)
                    }
                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        handler.postDelayed({ stepNext() }, pauseMs)
                    }
                }, null)
            }
        }

        stepNext()
    }
}
