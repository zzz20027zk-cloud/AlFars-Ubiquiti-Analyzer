package com.alfars.analyzer

import android.app.AlertDialog
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

private data class Radio(
    val name: String, val ip: String, val model: String, val role: String,
    val peer: String, val signal: Int?, val noise: Int?, val ccq: Int?,
    val frequency: Int?, val width: Int?
)

class MainActivity : AppCompatActivity() {
    private val radios = mutableListOf<Radio>()
    private lateinit var body: LinearLayout
    private lateinit var summary: TextView
    private var page = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        loadRadios()
        render()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun text(value: String, size: Float = 16f, bold: Boolean = false): TextView =
        TextView(this).apply {
            text = value; textSize = size; setTextColor(0xFF172033.toInt())
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
            gravity = Gravity.RIGHT
            setPadding(dp(8), dp(7), dp(8), dp(7))
        }

    private fun button(label: String, action: () -> Unit): Button = Button(this).apply {
        text = label; isAllCaps = false; setOnClickListener { action() }
    }

    private fun render() {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(0xFFF1F4FC.toInt()) }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(20), dp(18), dp(16)); setBackgroundColor(0xFF174EA6.toInt())
        }
        header.addView(TextView(this).apply { text = "Al-Fars Ubiquiti Analyzer"; textSize = 25f; setTextColor(-1); gravity = Gravity.CENTER; setPadding(0, dp(4), 0, dp(4)) })
        header.addView(TextView(this).apply { text = "محلل صحون Ubiquiti — فحص وقراءة فقط"; textSize = 16f; setTextColor(-1); gravity = Gravity.CENTER })
        root.addView(header)
        summary = text("الصحون المسجلة: ${radios.size} | لا يتم تعديل أي إعداد", 15f, true)
        summary.setBackgroundColor(-1); root.addView(summary)
        val nav = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        nav.addView(button("الصحون") { page = 0; render() }, LinearLayout.LayoutParams(0, dp(52), 1f))
        nav.addView(button("التشخيص") { page = 1; render() }, LinearLayout.LayoutParams(0, dp(52), 1f))
        nav.addView(button("القنوات") { page = 2; render() }, LinearLayout.LayoutParams(0, dp(52), 1f))
        root.addView(nav)
        val scroll = ScrollView(this)
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(8), dp(12), dp(20)) }
        scroll.addView(body); root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        when (page) { 0 -> devicesPage(); 1 -> diagnosisPage(); else -> channelsPage() }
        setContentView(root)
    }

    private fun card(title: String, detail: String) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(10), dp(12), dp(10)); setBackgroundColor(-1)
        }
        box.background = android.graphics.drawable.GradientDrawable().apply {
            setColor(-1); cornerRadius = dp(14).toFloat(); setStroke(dp(1), 0xFFD5DCE9.toInt())
        }
        box.addView(text(title, 18f, true)); box.addView(text(detail, 14f))
        val lp = LinearLayout.LayoutParams(-1, -2); lp.bottomMargin = dp(10); body.addView(box, lp)
    }

    private fun devicesPage() {
        body.addView(button("＋ إضافة صحن") { addRadioDialog() })
        body.addView(text("أضف بيانات الصحون وعلاقة كل صحن بالطرف المقابل. لا تُدخل كلمة مرور هنا في هذه النسخة.", 14f))
        if (radios.isEmpty()) card("لا توجد صحون مسجلة", "ابدأ بإضافة الصحن المرسل الرئيسي، ثم أضف الصحون المستقبلة وحدد اسم المرسل في خانة الطرف المقابل.")
        radios.forEachIndexed { index, r ->
            card("${index + 1}. ${r.name} — ${r.role}", "IP: ${r.ip}\nالموديل: ${r.model}\nالطرف المقابل: ${r.peer.ifBlank { "غير محدد" }}\nالإشارة: ${r.signal?.let { "$it dBm" } ?: "غير مدخلة"} | Noise: ${r.noise?.let { "$it dBm" } ?: "غير مدخل"} | CCQ: ${r.ccq?.let { "$it%" } ?: "غير مدخل"}")
            body.addView(button("حذف ${r.name}") { radios.removeAt(index); saveRadios(); render() })
        }
    }

    private fun addRadioDialog() {
        val fields = listOf("اسم الصحن", "IP", "الموديل كما يظهر في airOS", "الدور: مرسل قطاع / مستقبل / مرسل PTP", "اسم الطرف المقابل", "Signal dBm (اختياري)", "Noise Floor dBm (اختياري)", "CCQ % (اختياري)", "التردد MHz (اختياري)", "عرض القناة MHz (اختياري)")
        val inputs = fields.mapIndexed { i, hint -> EditText(this).apply {
            setSingleLine(true); this.hint = hint
            if (i == 5 || i == 6) inputType =  signedNumberType()
            if (i in 7..9) inputType = android.text.InputType.TYPE_CLASS_NUMBER
        } }
        val wrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), 0, dp(18), 0) }
        inputs.forEach { wrap.addView(it) }
        AlertDialog.Builder(this).setTitle("إضافة صحن — بيانات قراءة").setView(ScrollView(this).apply { addView(wrap) })
            .setPositiveButton("حفظ") { _, _ ->
                val name = inputs[0].text.toString().trim(); val ip = inputs[1].text.toString().trim()
                if (name.isBlank() || !ip.matches(Regex("\\d{1,3}(\\.\\d{1,3}){3}"))) {
                    Toast.makeText(this, "أدخل اسم الصحن وIP صحيحاً", Toast.LENGTH_LONG).show(); return@setPositiveButton
                }
                fun intAt(i: Int) = inputs[i].text.toString().toIntOrNull()
                radios.add(Radio(name, ip, inputs[2].text.toString().trim().ifBlank { "غير معروف" }, inputs[3].text.toString().trim().ifBlank { "غير محدد" }, inputs[4].text.toString().trim(), intAt(5), intAt(6), intAt(7), intAt(8), intAt(9)))
                saveRadios(); render()
            }.setNegativeButton("إلغاء", null).show()
    }

    private fun signedNumberType() = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_SIGNED or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL

    private fun diagnosisPage() {
        body.addView(text("ملخص الربط", 21f, true))
        if (radios.isEmpty()) { card("لا توجد بيانات", "أضف الصحون أولاً لتظهر خريطة العلاقات والتشخيص."); return }
        val aps = radios.filter { it.role.contains("مرسل") || it.role.contains("AP", true) }
        aps.forEach { ap ->
            val children = radios.filter { it.peer.equals(ap.name, true) || it.peer.equals(ap.ip, true) }
            card("المرسل الرئيسي/القطاع: ${ap.name}", "${ap.model} | ${ap.ip}\nعدد المستقبلات التي رُبطت به في السجل: ${children.size}\n" + if (children.isEmpty()) "لم تُسجل مستقبلات مرتبطة به. لا يمكن تأكيد الاتصال الفعلي من الاسم وحده." else children.joinToString("\n") { "• ${it.name} (${it.ip})" })
        }
        radios.forEach { r ->
            val findings = mutableListOf<String>()
            if (r.signal != null && r.noise != null) {
                val snr = r.signal - r.noise
                if (snr < 18) findings.add("SNR منخفض ($snr dB): افحص التوجيه والعوائق والتشويش")
                else findings.add("SNR = $snr dB: قراءة مقبولة مبدئياً، ويجب مقارنتها بالطرف الآخر")
                if (r.noise > -86) findings.add("Noise Floor مرتفع (${r.noise} dBm): احتمال ضوضاء/تداخل في الموقع")
            } else findings.add("بيانات Signal أو Noise ناقصة؛ لا يمكن الحكم على جودة الرابط")
            if (r.ccq != null && r.ccq < 85) findings.add("CCQ منخفض (${r.ccq}%): افحص retries والمحاذاة والتداخل")
            if (r.peer.isBlank()) findings.add("الطرف المقابل غير محدد؛ علاقة الربط غير مؤكدة")
            if (findings.isEmpty()) findings.add("لا تظهر مشكلة من القياسات المدخلة، لكن هذا ليس فحصاً مباشراً")
            card("تقييم ${r.name}", findings.joinToString("\n• ", prefix = "• ") + "\n\nتنبيه: هذا تقييم أولي للبيانات المدخلة يدوياً، وليس قراءة مباشرة من الصحن.")
        }
    }

    private fun channelsPage() {
        body.addView(text("تحليل القنوات والتشويش", 21f, true))
        card("مهم قبل اختيار القناة", "هذه النسخة لا تدّعي أنها تقيس الطيف كاملاً. فحص Wi‑Fi من الهاتف لا يكشف بالضرورة كل إشارات airMAX أو مصادر التشويش. لا تغيّر قناة المرسل قبل فحص الطرفين والتأكد من القنوات المسموحة في بلدك وموديل الجهاز.")
        val withFreq = radios.filter { it.frequency != null }
        if (withFreq.isEmpty()) card("لا توجد ترددات مسجلة", "أدخل تردد كل صحن من صفحة الصحون. ستظهر هنا مقارنة أولية للترددات المسجلة.")
        else {
            val grouped = withFreq.groupBy { it.frequency!! }.toSortedMap()
            grouped.forEach { (freq, group) -> card("${freq} MHz", "عدد الصحون المسجلة على هذا التردد: ${group.size}\n" + group.joinToString("\n") { "• ${it.name} — ${it.width ?: "؟"} MHz" }) }
            card("التوصية", "لا يمكن إعلان قناة خالية من التشويش من هذه البيانات وحدها. يلزم مسح airView/ spectrum من أجهزة تدعم ذلك، ثم مقارنة النتيجة مع الطرف المقابل.")
        }
    }

    private fun saveRadios() {
        val arr = JSONArray()
        radios.forEach { r -> arr.put(JSONObject().apply {
            put("name", r.name); put("ip", r.ip); put("model", r.model); put("role", r.role); put("peer", r.peer)
            put("signal", r.signal ?: JSONObject.NULL); put("noise", r.noise ?: JSONObject.NULL); put("ccq", r.ccq ?: JSONObject.NULL)
            put("frequency", r.frequency ?: JSONObject.NULL); put("width", r.width ?: JSONObject.NULL)
        }) }
        getSharedPreferences("alfars_radios", MODE_PRIVATE).edit().putString("items", arr.toString()).apply()
    }

    private fun loadRadios() {
        val raw = getSharedPreferences("alfars_radios", MODE_PRIVATE).getString("items", "[]") ?: "[]"
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                fun optional(k: String) = if (o.isNull(k)) null else o.optInt(k)
                radios.add(Radio(o.optString("name"), o.optString("ip"), o.optString("model"), o.optString("role"), o.optString("peer"), optional("signal"), optional("noise"), optional("ccq"), optional("frequency"), optional("width")))
            }
        }
    }
}
