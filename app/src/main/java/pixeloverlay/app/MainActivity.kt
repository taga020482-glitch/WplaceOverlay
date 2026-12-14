package pixeloverlay.app

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {
    private var wm: WindowManager? = null
    private var overlayRoot: LinearLayout? = null
    private var imageView: ImageView? = null
    private var sourceBitmap: Bitmap? = null
    private var gridCols = 48
    private var overlaySizePx = 560
    private var isLocked = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val layout = LinearLayout(this)
        layout.orientation = LinearLayout.VERTICAL
        layout.gravity = Gravity.CENTER
        layout.setPadding(48, 48, 48, 48)
        layout.setBackgroundColor(0xFF080B12.toInt())

        val title = TextView(this)
        title.text = "PIXEL STENCIL // WPLACE"
        title.textSize = 20f
        title.setTextColor(0xFF00FF88.toInt())
        title.setPadding(0, 0, 0, 24)

        val btnPerm = Button(this)
        btnPerm.text = "1. Разрешить показ поверх окон"
        btnPerm.setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            } else {
                Toast.makeText(this, "Разрешение уже включено!", Toast.LENGTH_SHORT).show()
            }
        }

        val btnPick = Button(this)
        btnPick.text = "2. Выбрать картинку из галереи"
        btnPick.setOnClickListener {
            val i = Intent(Intent.ACTION_GET_CONTENT)
            i.type = "image/*"
            @Suppress("DEPRECATION")
            startActivityForResult(Intent.createChooser(i, "Выбери арт для трафарета"), 505)
        }

        val btnStart = Button(this)
        btnStart.text = "3. Вывести трафарет поверх браузера"
        btnStart.setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "Сначала нажми кнопку 1!", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (sourceBitmap == null) {
                sourceBitmap = createDefaultHeartBitmap()
            }
            showStencilOverlay()
            moveTaskToBack(true)
        }

        layout.addView(title)
        layout.addView(btnPerm)
        layout.addView(btnPick)
        layout.addView(btnStart)
        setContentView(layout)
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 505 && resultCode == RESULT_OK && data?.data != null) {
            try {
                val stream = contentResolver.openInputStream(data.data!!)
                val bmp = BitmapFactory.decodeStream(stream)
                if (bmp != null) {
                    sourceBitmap = bmp
                    Toast.makeText(this, "Картинка загружена! Жми кнопку 3", Toast.LENGTH_SHORT).show()
                    refreshPixelArt()
                }
            } catch (e: Exception) {
                Toast.makeText(this, "Ошибка загрузки фото", Toast.LENGTH_SHORT).show()
            }
        }
    }
private fun createDefaultHeartBitmap(): Bitmap {
        val b = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Paint()
        p.color = Color.parseColor("#FF2A55")
        c.drawCircle(5f, 6f, 4f, p)
        c.drawCircle(11f, 6f, 4f, p)
        c.drawRect(3f, 6f, 13f, 11f, p)
        c.drawRect(5f, 11f, 11f, 13f, p)
        c.drawRect(7f, 13f, 9f, 15f, p)
        return b
    }

    private fun buildPixelatedWithGrid(src: Bitmap, cols: Int): Bitmap {
        val ratio = src.height.toFloat() / src.width.toFloat().coerceAtLeast(1f)
        val rows = (cols * ratio).toInt().coerceIn(8, 160)
        val small = Bitmap.createScaledBitmap(src, cols, rows, false)

        val cell = 12
        val outW = cols * cell
        val outH = rows * cell
        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)

        val pixelated = Bitmap.createScaledBitmap(small, outW, outH, false)
        canvas.drawBitmap(pixelated, 0f, 0f, null)

        val gridPaint = Paint()
        gridPaint.color = Color.argb(95, 255, 255, 255)
        gridPaint.strokeWidth = 1f

        for (x in 0..cols) {
            val px = x * cell.toFloat()
            canvas.drawLine(px, 0f, px, outH.toFloat(), gridPaint)
        }
        for (y in 0..rows) {
            val py = y * cell.toFloat()
            canvas.drawLine(0f, py, outW.toFloat(), py, gridPaint)
        }
        return out
    }

    private fun refreshPixelArt() {
        val src = sourceBitmap ?: return
        val iv = imageView ?: return
        val art = buildPixelatedWithGrid(src, gridCols)
        iv.setImageBitmap(art)
        val ratio = art.height.toFloat() / art.width.toFloat().coerceAtLeast(1f)
        iv.layoutParams = LinearLayout.LayoutParams(overlaySizePx, (overlaySizePx * ratio).toInt())
    }private fun showStencilOverlay() {
        if (overlayRoot != null) {
            refreshPixelArt()
            return
        }
        val wManager = getSystemService(WINDOW_SERVICE) as WindowManager
        wm = wManager

        val flag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            flag,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        )
        params.gravity = Gravity.TOP or Gravity.START
        params.x = 120
        params.y = 260

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL

        val barBg = GradientDrawable()
        barBg.setColor(0xDD101422.toInt())
        barBg.cornerRadius = 20f
        barBg.setStroke(2, 0xFF00FF88.toInt())

        val topBar = LinearLayout(this)
        topBar.orientation = LinearLayout.HORIZONTAL
        topBar.gravity = Gravity.CENTER_VERTICAL
        topBar.background = barBg
        topBar.setPadding(12, 6, 12, 6)

        val dragHandle = TextView(this)
        dragHandle.text = "✥"
        dragHandle.textSize = 16f
        dragHandle.setTextColor(0xFF00FF88.toInt())
        dragHandle.setPadding(8, 4, 14, 4)

        val btnMinus = Button(this)
        btnMinus.text = "-"
        btnMinus.setOnClickListener {
            overlaySizePx = (overlaySizePx - 45).coerceAtLeast(180)
            refreshPixelArt()
        }

        val btnPlus = Button(this)
        btnPlus.text = "+"
        btnPlus.setOnClickListener {
            overlaySizePx = (overlaySizePx + 45).coerceAtMost(980)
            refreshPixelArt()
        }

        val btnGrid = Button(this)
        btnGrid.text = "Px:$gridCols"
        btnGrid.setOnClickListener {
            gridCols = if (gridCols == 32) 48 else if (gridCols == 48) 64 else if (gridCols == 64) 96 else 32
            btnGrid.text = "Px:$gridCols"
            refreshPixelArt()
        }

        val btnLock = Button(this)
        btnLock.text = "🔓"
        btnLock.setOnClickListener {
            isLocked = !isLocked
            if (isLocked) {
                btnLock.text = "🔒"
                params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                Toast.makeText(this, "Трафарет зафиксирован: можно кликать сквозь него!", Toast.LENGTH_SHORT).show()
            } else {
                btnLock.text = "🔓"
                params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
            }
            wManager.updateViewLayout(root, params)
        }

        val btnClose = Button(this)
        btnClose.text = "✕"
        btnClose.setOnClickListener {
            wManager.removeView(root)
            overlayRoot = null
            imageView = null
        }

        topBar.addView(dragHandle)
        topBar.addView(btnMinus)
        topBar.addView(btnPlus)
        topBar.addView(btnGrid)
        topBar.addView(btnLock)
        topBar.addView(btnClose)

        val alphaSeek = SeekBar(this)
        alphaSeek.max = 90
        alphaSeek.progress = 55

        val iv = ImageView(this)
        iv.alpha = 0.55f
        iv.scaleType = ImageView.ScaleType.FIT_XY
        imageView = iv

        alphaSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                iv.alpha = (progress.coerceAtLeast(10)) / 100f
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        var ix = 0; var iy = 0; var tx = 0f; var ty = 0f
        val dragListener = View.OnTouchListener { _, e ->
            if (isLocked) return@OnTouchListener false
            if (e.action == MotionEvent.ACTION_DOWN) {
                ix = params.x; iy = params.y; tx = e.rawX; ty = e.rawY
                true
            } else if (e.action == MotionEvent.ACTION_MOVE) {
                params.x = ix + (e.rawX - tx).toInt()
                params.y = iy + (e.rawY - ty).toInt()
                wManager.updateViewLayout(root, params)
                true
            } else {
                false
            }
        }
        dragHandle.setOnTouchListener(dragListener)
        iv.setOnTouchListener(dragListener)

        root.addView(topBar)
        root.addView(alphaSeek)
        root.addView(iv)

        wManager.addView(root, params)
        overlayRoot = root
        refreshPixelArt()
    }
}
