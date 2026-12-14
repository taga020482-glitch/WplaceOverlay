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
        title.text = "AI AUTO DRAW PRO // UNLIMITED"
        title.textSize = 19f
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
                    while (optsBounds.outWidth / sample > 720 || optsBounds.outHeight / sample > 720) {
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
}
class DrawAccessibilityService : AccessibilityService() {
    companion object {
        var instance: DrawAccessibilityService? = null
    }

    private var wm: WindowManager? = null
    private var panelView: LinearLayout? = null
    private val handler = Handler(Looper.getMainLooper())
    private var isDrawing = false

    private var drawMode = 0
    private var detailLevel = 1
    private var speedLevel = 1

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
        val pv = panelView
        if (pv != null) {
            try { wm?.removeView(pv) } catch (e: Exception) {}
        }
    }

    fun showDrawPanel() {
        if (panelView != null) return
        val wManager = wm ?: return
        val flag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            (resources.displayMetrics.widthPixels * 0.92).toInt(),
            WindowManager.LayoutParams.WRAP_CONTENT,
            flag,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        )
        params.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        params.y = 80

        val bg = GradientDrawable()
        bg.setColor(0xEB0B0F1A.toInt())
        bg.cornerRadius = 24f
        bg.setStroke(3, 0xFF00FF88.toInt())

        val container = LinearLayout(this)
        container.orientation = LinearLayout.VERTICAL
        container.background = bg
        container.setPadding(20, 14, 20, 14)

        val header = LinearLayout(this)
        header.orientation = LinearLayout.HORIZONTAL
        header.gravity = Gravity.CENTER_VERTICAL

        val title = TextView(this)
        title.text = "AI ARTIST PRO (перетащи)"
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
        btnMode.text = "Режим: Копия"
        btnMode.textSize = 11f
        btnMode.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        btnMode.setOnClickListener {
            drawMode = (drawMode + 1) % 2
            btnMode.text = if (drawMode == 0) "Режим: Копия" else "Режим: Блоки"
        }

        val btnDetail = Button(this)
        btnDetail.text = "Дет: Выс"
        btnDetail.textSize = 11f
        btnDetail.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        btnDetail.setOnClickListener {
            detailLevel = (detailLevel + 1) % 3
            btnDetail.text = if (detailLevel == 0) "Дет: Средн" else if (detailLevel == 1) "Дет: Выс" else "Дет: Макс"
        }

        val btnSpeed = Button(this)
        btnSpeed.text = "Скор: 2x"
        btnSpeed.textSize = 11f
        btnSpeed.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        btnSpeed.setOnClickListener {
            speedLevel = (speedLevel + 1) % 3
            btnSpeed.text = if (speedLevel == 0) "Скор: 1x" else if (speedLevel == 1) "Скор: 2x" else "Скор: Турбо"
        }

        optRow.addView(btnMode)
        optRow.addView(btnDetail)
        optRow.addView(btnSpeed)

        val input = EditText(this)
        input.hint = "Промпт (если без фото)..."
        input.setHintTextColor(0xFF778899.toInt())
        input.setTextColor(Color.WHITE)
        input.textSize = 12f

        val btnRow = LinearLayout(this)
        btnRow.orientation = LinearLayout.HORIZONTAL

        val btnPhotoDraw = Button(this)
        btnPhotoDraw.text = "По фото"
        btnPhotoDraw.textSize = 12f
        btnPhotoDraw.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        btnPhotoDraw.setOnClickListener {
            val file = File(cacheDir, "selected_art.png")
            if (!file.exists()) {
                Toast.makeText(this, "Сначала выбери фото в кнопке 3!", Toast.LENGTH_SHORT).show()
            } else if (!isDrawing) {
                isDrawing = true
                minimized = true
                body.visibility = View.GONE
                btnMin.text = "+"
                title.text = "AI: Строю точную копию..."
                processPhotoAndDraw(file, title)
            }
        }

        val btnAiDraw = Button(this)
        btnAiDraw.text = "Промпт"
        btnAiDraw.textSize = 12f
        btnAiDraw.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        btnAiDraw.setOnClickListener {
            val prompt = input.text.toString().trim()
            if (prompt.isEmpty()) {
                Toast.makeText(this, "Впиши текст промпта!", Toast.LENGTH_SHORT).show()
            } else if (!isDrawing) {
                isDrawing = true
                minimized = true
                body.visibility = View.GONE
                btnMin.text = "+"
                title.text = "AI: Генерация линий..."
                generateAndDraw(prompt, title)
            }
        }

        val btnStop = Button(this)
        btnStop.text = "Стоп"
        btnStop.textSize = 12f
        btnStop.setOnClickListener {
            isDrawing = false
            title.text = "AI ARTIST (остановлено)"
        }

        val btnClose = Button(this)
        btnClose.text = "X"
        btnClose.textSize = 12f
        btnClose.setOnClickListener {
            isDrawing = false
            try { wManager.removeView(container) } catch (e: Exception) {}
            panelView = null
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
    }
private fun processPhotoAndDraw(file: File, titleView: TextView) {
        Thread {
            try {
                val src = BitmapFactory.decodeFile(file.absolutePath) ?: return@Thread
                val grid = if (detailLevel == 0) 72 else if (detailLevel == 1) 115 else 160
                val ratio = src.height.toFloat() / src.width.toFloat().coerceAtLeast(1f)
                val rows = (grid * ratio).toInt().coerceIn(32, 220)
                val scaled = Bitmap.createScaledBitmap(src, grid, rows, true)
                src.recycle()

                val gray = Array(rows) { y ->
                    IntArray(grid) { x ->
                        val c = scaled.getPixel(x, y)
                        (Color.red(c) * 30 + Color.green(c) * 59 + Color.blue(c) * 11) / 100
                    }
                }
                scaled.recycle()

                val strokes = JSONArray()

                if (drawMode == 1) {
                    val step = if (detailLevel == 2) 1 else 2
                    var y = 1
                    while (y < rows - 1) {
                        var x = 1
                        while (x < grid - 1) {
                            val lum = gray[y][x]
                            if (lum < 175) {
                                val startX = x
                                while (x < grid - 1 && gray[y][x] < 175) {
                                    x += step
                                }
                                val endX = (x - step).coerceAtLeast(startX)
                                val blockStroke = JSONArray()
                                val p1 = JSONArray(); p1.put(startX.toDouble() / grid); p1.put(y.toDouble() / rows)
                                val p2 = JSONArray(); p2.put((endX + 0.4) / grid); p2.put(y.toDouble() / rows)
                                blockStroke.put(p1)
                                blockStroke.put(p2)
                                strokes.put(blockStroke)
                            } else {
                                x += step
                            }
                        }
                        y += step
                    }
                } else {
                    val edge = Array(rows) { BooleanArray(grid) }
                    val sens = if (detailLevel == 2) 18 else 24
                    for (y in 1 until rows - 1) {
                        for (x in 1 until grid - 1) {
                            val gx = -gray[y - 1][x - 1] + gray[y - 1][x + 1] - 2 * gray[y][x - 1] + 2 * gray[y][x + 1] - gray[y + 1][x - 1] + gray[y + 1][x + 1]
                            val gy = -gray[y - 1][x - 1] - 2 * gray[y - 1][x] - gray[y - 1][x + 1] + gray[y + 1][x - 1] + 2 * gray[y + 1][x] + gray[y + 1][x + 1]
                            if (abs(gx) + abs(gy) > sens * 3) edge[y][x] = true
                        }
                    }

                    val visited = Array(rows) { BooleanArray(grid) }
                    val dirs = arrayOf(
                        intArrayOf(1, 0), intArrayOf(1, 1), intArrayOf(0, 1), intArrayOf(-1, 1),
                        intArrayOf(-1, 0), intArrayOf(-1, -1), intArrayOf(0, -1), intArrayOf(1, -1)
                    )

                    for (y in 1 until rows - 1) {
                        for (x in 1 until grid - 1) {
                            if (edge[y][x] && !visited[y][x]) {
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
                                    if (!found || line.length() >= 35) break
                                }
                                if (line.length() >= 2) strokes.put(line)
                            }
                        }
                    }

                    val shadeStep = if (detailLevel == 2) 2 else 3
                    var sy = 2
                    while (sy < rows - 2) {
                        var sx = 2
                        while (sx < grid - 2) {
                            if (gray[sy][sx] < 95) {
                                val shadeLine = JSONArray()
                                var cx = sx; var cy = sy
                                while (cx < grid - 2 && cy < rows - 2 && gray[cy][cx] < 95 && shadeLine.length() < 12) {
                                    val pt = JSONArray()
                                    pt.put(cx.toDouble() / grid.toDouble())
                                    pt.put(cy.toDouble() / rows.toDouble())
                                    shadeLine.put(pt)
                                    cx += 1; cy += 1
                                }
                                if (shadeLine.length() >= 2) strokes.put(shadeLine)
                                sx += shadeStep * 2
                            } else {
                                sx += shadeStep
                            }
                        }
                        sy += shadeStep
                    }
                }

                executeStrokesOnScreen(strokes, 0, titleView)
            } catch (e: Exception) {
                handler.post {
                    isDrawing = false
                    titleView.text = "AI: Ошибка обработки"
                }
            }
        }.start()
}
private fun generateAndDraw(prompt: String, titleView: TextView) {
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

                val strokes = JSONArray(content)
                executeStrokesOnScreen(strokes, 0, titleView)
            } catch (e: Exception) {
                handler.post {
                    isDrawing = false
                    titleView.text = "AI: Ошибка генерации"
                }
            }
        }.start()
    }

    private fun executeStrokesOnScreen(strokes: JSONArray, index: Int, titleView: TextView) {
        if (!isDrawing || index >= strokes.length()) {
            handler.post {
                isDrawing = false
                titleView.text = "AI: Готово (" + strokes.length() + " штр.)!"
            }
            return
        }

        val dm = resources.displayMetrics
        val w = dm.widthPixels.toFloat()
        val h = dm.heightPixels.toFloat()
        val boxSize = w * 0.74f
        val offsetX = (w - boxSize) * 0.5f
        val offsetY = (h - boxSize) * 0.5f

        val pts = strokes.optJSONArray(index)
        if (pts == null || pts.length() < 2) {
            executeStrokesOnScreen(strokes, index + 1, titleView)
            return
        }

        val path = Path()
        for (i in 0 until pts.length()) {
            val pt = pts.optJSONArray(i) ?: continue
            val nx = pt.optDouble(0, 0.5).toFloat().coerceIn(0.05f, 0.95f)
            val ny = pt.optDouble(1, 0.5).toFloat().coerceIn(0.05f, 0.95f)
            val sx = offsetX + nx * boxSize
            val sy = offsetY + ny * boxSize
            if (i == 0) path.moveTo(sx, sy) else path.lineTo(sx, sy)
        }

        val baseMs = if (speedLevel == 0) 45L else if (speedLevel == 1) 22L else 12L
        val pauseMs = if (speedLevel == 0) 65L else if (speedLevel == 1) 30L else 15L
        val dur = (pts.length() * baseMs).coerceIn(35L, 420L)
        val strokeDesc = GestureDescription.StrokeDescription(path, 0, dur)
        val gesture = GestureDescription.Builder().addStroke(strokeDesc).build()

        handler.post {
            titleView.text = "AI: Штрих " + (index + 1) + "/" + strokes.length()
            dispatchGesture(gesture, object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    handler.postDelayed({ executeStrokesOnScreen(strokes, index + 1, titleView) }, pauseMs)
                }
                override fun onCancelled(gestureDescription: GestureDescription?) {
                    handler.postDelayed({ executeStrokesOnScreen(strokes, index + 1, titleView) }, pauseMs)
                }
            }, null)
        }
    }
}
