package com.alfars.analyzer

import android.app.AlertDialog
import android.os.Bundle
import android.view.Gravity
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import org.json.JSONObject
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.Executors
import kotlin.math.min

class MainActivity : AppCompatActivity() {
    private val pool = Executors.newFixedThreadPool(12)
    private lateinit var log: TextView
    private lateinit var subnet: EditText
    private var selectedIp: String? = null
    private var connectedSession: Session? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(18,18,18,18); setBackgroundColor(0xFFF3F6FC.toInt()) }
        root.addView(TextView(this).apply { text="الفارس | محلل Ubiquiti الميداني"; textSize=22f; gravity=Gravity.CENTER; setTextColor(0xFF174EA6.toInt()) })
        root.addView(TextView(this).apply { text="اكتشاف عبر الشبكة المحلية ثم اتصال SSH وقراءة القياسات الفعلية فقط."; textSize=14f })
        subnet = EditText(this).apply { hint="نطاق الشبكة مثل 192.168.1.0/24"; setSingleLine(true); setText("192.168.1.0/24") }
        root.addView(subnet)
        root.addView(Button(this).apply { text="البحث عن صحون Ubiquiti (منفذ SSH)"; setOnClickListener { discover() } })
        root.addView(Button(this).apply { text="الاتصال بالجهاز المحدد"; setOnClickListener { selectedIp?.let { credentialsDialog(it) } ?: say("اختر عنوان IP من نتائج البحث أولاً") } })
        log = TextView(this).apply { textSize=14f; setTextColor(0xFF172033.toInt()); setPadding(8,12,8,12); text="جاهز للبحث. تأكد أن الهاتف على نفس الشبكة أو لديه مسار إلى الأجهزة." }
        val scroll = ScrollView(this); scroll.addView(log); root.addView(scroll, LinearLayout.LayoutParams(-1,0,1f))
        setContentView(root)
    }

    private fun say(s: String) { runOnUiThread { log.append("\n\n$s") } }

    private fun discover() {
        val value = subnet.text.toString().trim()
        val base = value.substringBefore("/")
        val prefix = value.substringAfter("/", "24").toIntOrNull()
        val octets = base.split(".").mapNotNull { it.toIntOrNull() }
        if (octets.size != 4 || prefix == null || prefix !in 24..30 || octets.any { it !in 0..255 }) { say("أدخل شبكة IPv4 صحيحة بقناع من /24 إلى /30"); return }
        val stem = octets.take(3).joinToString(".")
        say("بدأ فحص $value على TCP/22. هذا يكتشف الأجهزة التي تقبل SSH فقط، ولا يثبت وحده أنها Ubiquiti.")
        val start = if (prefix == 24) 1 else 1
        val end = min(254, (1 shl (32-prefix)) - 2 + (octets[3] / (1 shl (32-prefix))) * (1 shl (32-prefix)))
        for (i in start..end) {
            val ip = "$stem.$i"
            pool.execute {
                try { Socket().use { it.connect(InetSocketAddress(ip,22),650); selectedIp=ip; say("منفذ SSH متاح: $ip (عنوان الجهاز المحدد تلقائياً؛ غيّره بإعادة الفحص أو أدخله لاحقاً)") } } catch (_: Exception) { }
            }
        }
        say("اكتمل إرسال فحوصات الاكتشاف. قد تظهر النتائج تباعاً.")
    }

    private fun credentialsDialog(ip: String) {
        val box = LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(24,8,24,0) }
        val user = EditText(this).apply { hint="اسم المستخدم"; setText("ubnt") }
        val pass = EditText(this).apply { hint="كلمة المرور"; inputType=android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD }
        box.addView(user); box.addView(pass)
        AlertDialog.Builder(this).setTitle("اتصال SSH — $ip").setMessage("تُستخدم البيانات لهذه الجلسة فقط ولا تُحفظ.").setView(box)
            .setPositiveButton("اتصال") { _,_ -> connectReadOnly(ip,user.text.toString(),pass.text.toString()) }.setNegativeButton("إلغاء",null).show()
    }

    private fun connectReadOnly(ip:String, username:String, password:String) {
        say("جارٍ الاتصال بـ $ip ...")
        pool.execute {
            var session: Session? = null
            try {
                val jsch=JSch(); session=jsch.getSession(username,ip,22); session.setPassword(password)
                // First-use trust is explicit: show server fingerprint before running any command.
                session.setConfig("StrictHostKeyChecking","no"); session.connect(10000)
                val hostKey=session.hostKey
                val fp=hostKey.getFingerPrint(JSch())
                val connected = session!!
                runOnUiThread {
                    AlertDialog.Builder(this).setTitle("تحقق من هوية الجهاز").setMessage("بصمة SSH للجهاز $ip:\n$fp\n\nتأكد من البصمة عبر مصدر موثوق قبل المتابعة. هل تثق بهذا الجهاز لهذه الجلسة؟")
                        .setPositiveButton("أثق بهذه الجلسة") { _,_ -> pool.execute { readDevice(connected,ip) } }
                        .setNegativeButton("رفض") { _,_ -> connected.disconnect(); say("تم رفض بصمة الجهاز وإغلاق الاتصال") }.setOnCancelListener { connected.disconnect() }.show()
                }
            } catch(e:Exception) { session?.disconnect(); say("فشل الاتصال: ${e.message}") }
        }
    }

    private fun exec(session:Session, command:String):String {
        val channel=session.openChannel("exec") as com.jcraft.jsch.ChannelExec
        channel.setCommand(command); channel.setInputStream(null); val out=channel.inputStream; channel.connect(7000)
        val bytes=java.io.ByteArrayOutputStream(); val buf=ByteArray(2048); val until=System.currentTimeMillis()+9000
        while(System.currentTimeMillis()<until) { while(out.available()>0) { val n=out.read(buf); if(n>0) bytes.write(buf,0,n) }; if(channel.isClosed) break; Thread.sleep(100) }
        channel.disconnect(); return bytes.toString("UTF-8").take(18000)
    }

    private fun readDevice(session:Session, ip:String) {
        try {
            val version=exec(session,"cat /etc/version 2>/dev/null")
            val status=exec(session,"mca-status 2>/dev/null")
            val wireless=exec(session,"iwconfig 2>/dev/null")
            val stations=exec(session,"wstalist 2>/dev/null")
            val interfaces=exec(session,"ifconfig 2>/dev/null")
            val uptime=exec(session,"uptime 2>/dev/null")
            val parsed=parseStatus(status)
            val report=buildString {
                append("قراءة فعلية من $ip\n")
                append("الإصدار/الموديل حسب النظام: ${version.ifBlank { "لم يُرجع الجهاز بيانات" }.trim()}\n")
                append("مدة التشغيل: ${uptime.trim().ifBlank { "غير متاحة" }}\n\n")
                append("القياسات المستخرجة من mca-status:\n")
                append(parsed.ifBlank { "لم أستطع استخراج حقول قياس معروفة؛ راجع النص الخام أدناه." })
                append("\n\nتحليل أولي:\n${diagnose(status,wireless)}\n")
                append("\nالمحطات المرتبطة (wstalist):\n${stations.take(4500).ifBlank { "الأمر غير مدعوم أو لا توجد بيانات" }}\n")
                append("\nواجهات الشبكة (ifconfig):\n${interfaces.take(2200)}\n")
                append("\nمخرجات الحالة الخام:\n${status.take(5000)}\n")
                append("\nتنبيه: لم يتم تنفيذ أي أمر تغيير أو حفظ أو إعادة تشغيل. القناة الأفضل لا تُحدد من mca-status وحده؛ يلزم مسح طيف airView على الجهاز والطرف المقابل.")
            }
            say(report)
            connectedSession=session
        } catch(e:Exception) { say("تعذر قراءة الجهاز: ${e.message}"); session.disconnect() }
    }

    private fun parseStatus(raw:String):String {
        val keys=listOf("deviceName","deviceModel","fwVersion","wirelessMode","frequency","channelWidth","signal","noise","noisefloor","ccq","airmax","txRate","rxRate","distance"," uptime")
        val out=mutableListOf<String>()
        try { val j=JSONObject(raw); keys.forEach { k -> if(j.has(k)) out.add("$k: ${j.opt(k)}") } } catch (_:Exception) {
            keys.forEach { key -> Regex("(?i)\\\"?$key\\\"?\\s*[:=]\\s*\\\"?([^,\\n\\\"]+)").find(raw)?.let { out.add("$key: ${it.groupValues[1].trim()}") } }
        }
        return out.distinct().joinToString("\n")
    }

    private fun diagnose(status:String, wireless:String):String {
        val all=(status+"\n"+wireless).lowercase(); val notes=mutableListOf<String>()
        val sig=Regex("(?:signal|signalstrength)[^0-9-]*(-?\\d+)").find(all)?.groupValues?.get(1)?.toIntOrNull()
        val noise=Regex("(?:noise|noisefloor)[^0-9-]*(-?\\d+)").find(all)?.groupValues?.get(1)?.toIntOrNull()
        val ccq=Regex("ccq[^0-9]*(\\d+)").find(all)?.groupValues?.get(1)?.toIntOrNull()
        if(sig!=null && sig < -75) notes.add("إشارة ضعيفة ($sig dBm): افحص المحاذاة وخط النظر والكابل والعوائق.")
        if(sig!=null && noise!=null) { val snr=sig-noise; notes.add("SNR المحسوب: $snr dB."); if(snr<20) notes.add("SNR منخفض؛ افحص التداخل والمحاذاة وعرض القناة.") }
        if(noise!=null && noise > -85) notes.add("Noise Floor مرتفع ($noise dBm): احتمال ارتفاع الضوضاء؛ يلزم مسح طيف فعلي.")
        if(ccq!=null && ccq<85) notes.add("CCQ منخفض ($ccq%): افحص retries والتداخل والمحاذاة والتحميل.")
        if(notes.isEmpty()) notes.add("لم تُستخرج مؤشرات كافية لإثبات مشكلة. لا يعني ذلك أن الرابط سليم.")
        notes.add("لا تعتمد على رقم منفرد لتغيير القناة؛ افحص طرفي الرابط معاً.")
        return notes.joinToString("\n• ",prefix="• ")
    }

    override fun onDestroy() { connectedSession?.disconnect(); pool.shutdownNow(); super.onDestroy() }
}
