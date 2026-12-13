package com.example.garland

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.hardware.ConsumerIrManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.*

class MainActivity : Activity() {

    private var ir: ConsumerIrManager? = null
    private val handler = Handler(Looper.getMainLooper())
    private val prefs by lazy { getSharedPreferences("codes", Context.MODE_PRIVATE) }
    private val names = listOf("ON", "TIMER", "OFF", "1", "2", "3", "4", "5", "6", "7", "8", "DIM-", "DIM+")
    private val remoteButtons = mutableMapOf<String, Button>()

    private var lastSent = -1
    private var lastAddr = 0
    private var lastCmd = 0
    private var running = false
    private lateinit var addrEt: EditText
    private lateinit var cmdEt: EditText
    private lateinit var extSw: Switch
    private lateinit var sweepSw: Switch
    private lateinit var status: TextView
    private lateinit var autoBtn: Button

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ir = getSystemService(Context.CONSUMER_IR_SERVICE) as? ConsumerIrManager

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(32), dp(12), dp(12)) }
        val tabs = LinearLayout(this)
        val tabRemote = Button(this).apply { text = "Пульт" }
        val tabScan = Button(this).apply { text = "Подбор" }
        tabs.addView(tabRemote, LinearLayout.LayoutParams(0, -2, 1f))
        tabs.addView(tabScan, LinearLayout.LayoutParams(0, -2, 1f))
        val remote = buildRemote()
        val scan = buildScan()
        scan.visibility = View.GONE
        tabRemote.setOnClickListener { stopAuto(); remote.visibility = View.VISIBLE; scan.visibility = View.GONE; refreshRemote() }
        tabScan.setOnClickListener { remote.visibility = View.GONE; scan.visibility = View.VISIBLE }
        root.addView(tabs)
        root.addView(remote, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(scan, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)

        if (ir == null || ir?.hasIrEmitter() != true) {
            Toast.makeText(this, "ИК-порт не найден на этом устройстве", Toast.LENGTH_LONG).show()
        }
    }

    override fun onPause() { super.onPause(); stopAuto() }

    private fun nec(addr: Int, cmd: Int, ext: Boolean): IntArray {
        val bits: Long = if (ext)
            (addr and 0xFFFF).toLong() or ((cmd and 0xFF).toLong() shl 16) or (((cmd.inv()) and 0xFF).toLong() shl 24)
        else
            (addr and 0xFF).toLong() or (((addr.inv()) and 0xFF).toLong() shl 8) or
                ((cmd and 0xFF).toLong() shl 16) or (((cmd.inv()) and 0xFF).toLong() shl 24)
        val p = ArrayList<Int>()
        p += 9000; p += 4500
        for (i in 0 until 32) {
            p += 560
            p += if ((bits shr i) and 1L == 1L) 1690 else 560
        }
        p += 560
        return p.toIntArray()
    }

    private fun send(addr: Int, cmd: Int, ext: Boolean) {
        val m = ir
        if (m == null || !m.hasIrEmitter()) {
            Toast.makeText(this, "Нет ИК-порта", Toast.LENGTH_SHORT).show(); return
        }
        try { m.transmit(38000, nec(addr, cmd, ext)) }
        catch (e: Exception) { Toast.makeText(this, "Ошибка: ${e.message}", Toast.LENGTH_SHORT).show() }
    }

    private fun buildRemote(): View {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun row(vararg n: String) {
            val r = LinearLayout(this)
            for (name in n) {
                val b = Button(this).apply {
                    text = name; textSize = 18f
                    setOnClickListener { pressed(name) }
                    setOnLongClickListener {
                        prefs.edit().remove(name).apply(); refreshRemote()
                        Toast.makeText(context, "Кнопка $name очищена", Toast.LENGTH_SHORT).show(); true
                    }
                }
                remoteButtons[name] = b
                r.addView(b, LinearLayout.LayoutParams(0, dp(72), 1f))
            }
            col.addView(r)
        }
        row("ON", "TIMER", "OFF")
        row("1", "2"); row("3", "4"); row("5", "6"); row("7", "8")
        row("DIM-", "DIM+")
        val hint = TextView(this).apply {
            text = "Долгое нажатие — очистить кнопку. Серые кнопки ещё не назначены (вкладка «Подбор»)."
            setPadding(dp(4), dp(12), dp(4), 0)
        }
        col.addView(hint)
        refreshRemote()
        return col
    }

    private fun refreshRemote() {
        for ((n, b) in remoteButtons) b.alpha = if (prefs.contains(n)) 1f else 0.35f
    }

    private fun pressed(name: String) {
        val s = prefs.getString(name, null)
        if (s == null) {
            Toast.makeText(this, "Не назначено — найдите код на вкладке «Подбор»", Toast.LENGTH_SHORT).show(); return
        }
        val (a, c, e) = s.split(",")
        send(a.toInt(), c.toInt(), e == "1")
    }

    private fun buildScan(): View {
        val sv = ScrollView(this)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(4), dp(8), dp(4), dp(8)) }
        sv.addView(col)

        col.addView(TextView(this).apply {
            text = "Направьте ИК-порт (сверху телефона) на гирлянду и нажмите «Авто». " +
                "Как только гирлянда отреагирует — жмите «Стоп», при необходимости вернитесь кнопкой «◀», " +
                "затем «✓ Сработало» и выберите, какой кнопке это назначить."
        })

        fun labeled(label: String, et: EditText) {
            val r = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
            r.addView(TextView(this).apply { text = label }, LinearLayout.LayoutParams(0, -2, 2f))
            r.addView(et, LinearLayout.LayoutParams(0, -2, 1f))
            col.addView(r)
        }
        addrEt = EditText(this).apply { setText("00"); inputType = InputType.TYPE_CLASS_TEXT }
        cmdEt = EditText(this).apply { setText("00"); inputType = InputType.TYPE_CLASS_TEXT }
        labeled("Адрес (hex), с которого начать", addrEt)
        labeled("Команда (hex), с которой начать", cmdEt)
        extSw = Switch(this).apply { text = "Расширенный NEC (16-бит адрес)" }
        sweepSw = Switch(this).apply { text = "Перебирать адрес, а не команду" }
        col.addView(extSw); col.addView(sweepSw)

        status = TextView(this).apply { text = "—"; textSize = 22f; gravity = Gravity.CENTER; setPadding(0, dp(16), 0, dp(16)) }
        col.addView(status)

        val r1 = LinearLayout(this)
        val back = Button(this).apply { text = "◀"; setOnClickListener { stopAuto(); stepTo(-1) } }
        autoBtn = Button(this).apply { text = "▶ Авто"; setOnClickListener { if (running) stopAuto() else startAuto() } }
        val next = Button(this).apply { text = "▶|"; setOnClickListener { stopAuto(); stepTo(+1) } }
        val again = Button(this).apply { text = "Ещё раз"; setOnClickListener { stopAuto(); if (lastSent >= 0) sendAt(lastSent) } }
        for (b in listOf(back, autoBtn, next, again)) r1.addView(b, LinearLayout.LayoutParams(0, dp(60), 1f))
        col.addView(r1)

        col.addView(Button(this).apply {
            text = "✓ Сработало"; textSize = 18f
            setOnClickListener { stopAuto(); saveDialog() }
        }, LinearLayout.LayoutParams(-1, dp(64)))
        col.addView(Button(this).apply {
            text = "Сброс"; setOnClickListener { stopAuto(); lastSent = -1; status.text = "—" }
        })
        return sv
    }

    private fun maxVal() = if (sweepSw.isChecked && extSw.isChecked) 0xFFFF else 0xFF

    private fun startAuto() {
        if (lastSent < 0) {
            val start = (if (sweepSw.isChecked) addrEt else cmdEt).text.toString().trim().toIntOrNull(16) ?: 0
            lastSent = start - 1
        }
        running = true; autoBtn.text = "⏸ Стоп"
        handler.post(tick)
    }

    private fun stopAuto() {
        running = false
        handler.removeCallbacks(tick)
        if (::autoBtn.isInitialized) autoBtn.text = "▶ Авто"
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            sendAt(lastSent + 1)
            handler.postDelayed(this, 800)
        }
    }

    private fun stepTo(delta: Int) {
        if (lastSent < 0) {
            val start = (if (sweepSw.isChecked) addrEt else cmdEt).text.toString().trim().toIntOrNull(16) ?: 0
            sendAt(start)
        } else sendAt(lastSent + delta)
    }

    private fun sendAt(v: Int) {
        val m = maxVal() + 1
        val x = ((v % m) + m) % m
        lastSent = x
        val baseA = addrEt.text.toString().trim().toIntOrNull(16) ?: 0
        val baseC = cmdEt.text.toString().trim().toIntOrNull(16) ?: 0
        val a = if (sweepSw.isChecked) x else baseA
        val c = if (sweepSw.isChecked) baseC else x
        lastAddr = a; lastCmd = c
        send(a, c, extSw.isChecked)
        status.text = if (extSw.isChecked) String.format("адрес %04X  команда %02X", a, c)
        else String.format("адрес %02X  команда %02X", a, c)
    }

    private fun saveDialog() {
        if (lastSent < 0) { Toast.makeText(this, "Сначала отправьте хоть один код", Toast.LENGTH_SHORT).show(); return }
        AlertDialog.Builder(this)
            .setTitle("Назначить на кнопку")
            .setItems(names.toTypedArray()) { _, i ->
                prefs.edit().putString(names[i], "$lastAddr,$lastCmd,${if (extSw.isChecked) 1 else 0}").apply()
                Toast.makeText(this, "Сохранено: ${names[i]}", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }
}
