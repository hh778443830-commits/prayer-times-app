package com.example.prayervault

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.CountDownTimer
import android.view.LayoutInflater
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.example.prayervault.databinding.ActivityMainBinding
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val client = OkHttpClient.Builder()
        .callTimeout(15, TimeUnit.SECONDS)
        .build()

    private var timings: Map<String, String> = emptyMap()
    private var countdown: CountDownTimer? = null
    private var hijriTapCount = 0
    private var hijriTapLast = 0L

    private val prayerOrder = listOf("Fajr", "Sunrise", "Dhuhr", "Asr", "Maghrib", "Isha")
    private val prayerNames = mapOf(
        "Fajr" to "الفجر",
        "Sunrise" to "الشروق",
        "Dhuhr" to "الظهر",
        "Asr" to "العصر",
        "Maghrib" to "المغرب",
        "Isha" to "العشاء"
    )

    private val locationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        loadPrayerTimes()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnSettings.setOnClickListener { showSettingsDialog() }
        binding.btnRefresh.setOnClickListener { loadPrayerTimes() }
        binding.textHijri.setOnClickListener { handleHijriTap() }

        binding.textGregorian.text = formatGregorian(Date())
        ensureLocationThenLoad()
    }

    override fun onDestroy() {
        countdown?.cancel()
        super.onDestroy()
    }

    private fun ensureLocationThenLoad() {
        val fine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
        val coarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION)
        val hasCity = Prefs.getCity(this).isNotBlank() && Prefs.getCountry(this).isNotBlank()
        if (hasCity || fine == PackageManager.PERMISSION_GRANTED || coarse == PackageManager.PERMISSION_GRANTED) {
            loadPrayerTimes()
        } else {
            locationPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    private fun handleHijriTap() {
        val now = System.currentTimeMillis()
        if (now - hijriTapLast > 1500) hijriTapCount = 0
        hijriTapLast = now
        hijriTapCount++
        if (hijriTapCount >= 5) {
            hijriTapCount = 0
            showPinDialog()
        }
    }

    private fun showPinDialog() {
        val input = EditText(this).apply {
            hint = "••••"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or
                    android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD
            setPadding(48, 32, 48, 16)
        }
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.enter_pin))
            .setMessage(getString(R.string.pin_hint))
            .setView(input)
            .setPositiveButton("دخول") { _, _ ->
                val entered = input.text?.toString()?.trim().orEmpty()
                if (entered == Prefs.getPin(this)) {
                    startActivity(Intent(this, VaultActivity::class.java))
                } else {
                    Toast.makeText(this, getString(R.string.pin_wrong), Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun showSettingsDialog() {
        val view = LayoutInflater.from(this).inflate(R.layout.dialog_settings, null)
        val city = view.findViewById<EditText>(R.id.editCity)
        val country = view.findViewById<EditText>(R.id.editCountry)
        val method = view.findViewById<EditText>(R.id.editMethod)
        val pin = view.findViewById<EditText>(R.id.editPin)

        city.setText(Prefs.getCity(this))
        country.setText(Prefs.getCountry(this))
        method.setText(Prefs.getMethod(this))

        AlertDialog.Builder(this)
            .setTitle(getString(R.string.settings))
            .setView(view)
            .setPositiveButton(getString(R.string.save)) { _, _ ->
                val m = method.text.toString().trim().ifBlank { "4" }
                val p = pin.text.toString().trim()
                if (p.isNotEmpty() && p.length < 4) {
                    Toast.makeText(this, "الرمز يجب أن يكون 4 أرقام على الأقل", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                Prefs.saveSettings(this, city.text.toString(), country.text.toString(), m, p.ifBlank { null })
                loadPrayerTimes()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun loadPrayerTimes() {
        binding.textLocation.text = getString(R.string.location_loading)
        binding.btnRefresh.isEnabled = false

        lifecycleScope.launch {
            try {
                val result = withContext(Dispatchers.IO) { fetchTimings() }
                timings = result.timings
                binding.textLocation.text = result.locationLabel
                binding.textHijri.text = result.hijriLabel
                binding.textGregorian.text = formatGregorian(Date())
                binding.methodBadge.text = methodName(Prefs.getMethod(this@MainActivity))
                renderTimings()
                startCountdown()
            } catch (e: Exception) {
                binding.textLocation.text = "تعذر تحميل المواقيت. تحقق من الاتصال أو الإعدادات."
                Toast.makeText(this@MainActivity, "خطأ: ${e.message ?: "غير معروف"}", Toast.LENGTH_SHORT).show()
            } finally {
                binding.btnRefresh.isEnabled = true
            }
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun fetchTimings(): PrayerResult {
        val method = Prefs.getMethod(this).ifBlank { "4" }
        val city = Prefs.getCity(this).trim()
        val country = Prefs.getCountry(this).trim()

        val url = if (city.isNotEmpty() && country.isNotEmpty()) {
            "https://api.aladhan.com/v1/timingsByCity?city=${enc(city)}&country=${enc(country)}&method=${enc(method)}"
        } else {
            val loc = getLastLocation()
            if (loc != null) {
                "https://api.aladhan.com/v1/timings?latitude=${loc.first}&longitude=${loc.second}&method=${enc(method)}"
            } else {
                // fallback
                "https://api.aladhan.com/v1/timingsByCity?city=Riyadh&country=Saudi%20Arabia&method=${enc(method)}"
            }
        }

        val req = Request.Builder().url(url).get().build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("HTTP ${resp.code}")
            val body = resp.body?.string() ?: error("Empty body")
            val root = JSONObject(body)
            if (root.optInt("code") != 200) error("API error")
            val data = root.getJSONObject("data")
            val timingsJson = data.getJSONObject("timings")
            val map = mutableMapOf<String, String>()
            for (k in prayerOrder) {
                map[k] = cleanTime(timingsJson.optString(k, "--:--"))
            }

            val dateObj = data.optJSONObject("date")
            val hijri = dateObj?.optJSONObject("hijri")
            val hijriLabel = if (hijri != null) {
                val day = hijri.optString("day")
                val monthObj = hijri.optJSONObject("month")
                val month = monthObj?.optString("ar")?.ifBlank { monthObj.optString("en") } ?: ""
                val year = hijri.optString("year")
                "$day $month $year هـ"
            } else "—"

            val meta = data.optJSONObject("meta")
            val tz = meta?.optString("timezone")?.replace("_", " ") ?: ""
            val locationLabel = when {
                city.isNotEmpty() && country.isNotEmpty() -> "$city، $country"
                tz.isNotEmpty() -> "موقعك الحالي • $tz"
                else -> "موقعك الحالي"
            }

            return PrayerResult(map, hijriLabel, locationLabel)
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun getLastLocation(): Pair<Double, Double>? {
        val fine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
        val coarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION)
        if (fine != PackageManager.PERMISSION_GRANTED && coarse != PackageManager.PERMISSION_GRANTED) return null

        val fused = LocationServices.getFusedLocationProviderClient(this)
        return try {
            val token = CancellationTokenSource()
            val loc = fused.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, token.token)
                .awaitResult()
            if (loc != null) Pair(loc.latitude, loc.longitude)
            else {
                val last = fused.lastLocation.awaitResult()
                if (last != null) Pair(last.latitude, last.longitude) else null
            }
        } catch (_: Exception) {
            null
        }
    }

    // Simple await helper for Tasks without extra deps
    private suspend fun <T> com.google.android.gms.tasks.Task<T>.awaitResult(): T? =
        withContext(Dispatchers.IO) {
            try {
                com.google.android.gms.tasks.Tasks.await(this@awaitResult, 10, TimeUnit.SECONDS)
            } catch (_: Exception) {
                null
            }
        }

    private fun renderTimings() {
        val container = binding.timesContainer
        container.removeAllViews()
        val nextKey = computeNextPrayer()?.key

        for (key in prayerOrder) {
            val row = LayoutInflater.from(this).inflate(R.layout.item_prayer_time, container, false)
            val name = row.findViewById<TextView>(R.id.prayerName)
            val time = row.findViewById<TextView>(R.id.prayerTime)
            val badge = row.findViewById<TextView>(R.id.nextBadge)
            val root = row.findViewById<LinearLayout>(R.id.prayerRowRoot)

            name.text = prayerNames[key] ?: key
            val raw = timings[key] ?: "--:--"
            time.text = format12h(raw)

            val isNext = key == nextKey
            badge.visibility = if (isNext) android.view.View.VISIBLE else android.view.View.GONE
            root.setBackgroundResource(if (isNext) R.drawable.bg_prayer_active else R.drawable.bg_prayer_normal)
            container.addView(row)
        }
    }

    private fun startCountdown() {
        countdown?.cancel()
        val next = computeNextPrayer() ?: return
        binding.textNextPrayerName.text = prayerNames[next.key] ?: next.key
        binding.textNextPrayerTime.text = "الساعة ${format12h(next.timeStr)}" + if (next.tomorrow) " (غدًا)" else " (اليوم)"

        val diff = next.target.timeInMillis - System.currentTimeMillis()
        countdown = object : CountDownTimer(diff.coerceAtLeast(0), 1000) {
            override fun onTick(millisUntilFinished: Long) {
                val total = millisUntilFinished / 1000
                val h = total / 3600
                val m = (total % 3600) / 60
                val s = total % 60
                binding.textCountdown.text = String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
            }

            override fun onFinish() {
                renderTimings()
                startCountdown()
            }
        }.start()
        renderTimings()
    }

    private fun computeNextPrayer(): NextPrayer? {
        if (timings.isEmpty()) return null
        val now = Calendar.getInstance()
        for (key in prayerOrder) {
            val t = timings[key] ?: continue
            val cal = calendarForTime(t) ?: continue
            if (cal.after(now)) return NextPrayer(key, t, cal, false)
        }
        // tomorrow fajr
        val fajr = timings["Fajr"] ?: return null
        val cal = calendarForTime(fajr) ?: return null
        cal.add(Calendar.DAY_OF_YEAR, 1)
        return NextPrayer("Fajr", fajr, cal, true)
    }

    private fun calendarForTime(hhmm: String): Calendar? {
        val parts = cleanTime(hhmm).split(":")
        if (parts.size < 2) return null
        val h = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        return Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, h)
            set(Calendar.MINUTE, m)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
    }

    private fun cleanTime(t: String): String = t.split(" ")[0].trim()

    private fun format12h(hhmm: String): String {
        val clean = cleanTime(hhmm)
        val parts = clean.split(":")
        if (parts.size < 2) return clean
        val h = parts[0].toIntOrNull() ?: return clean
        val m = parts[1].toIntOrNull() ?: return clean
        val period = if (h >= 12) "م" else "ص"
        val h12 = when {
            h == 0 -> 12
            h > 12 -> h - 12
            else -> h
        }
        return String.format(Locale.US, "%d:%02d %s", h12, m, period)
    }

    private fun formatGregorian(date: Date): String {
        val fmt = SimpleDateFormat("EEEE، d MMMM yyyy", Locale("ar"))
        return fmt.format(date)
    }

    private fun methodName(code: String): String = when (code) {
        "4" -> "أم القرى"
        "5" -> "الهيئة المصرية"
        "3" -> "رابطة العالم الإسلامي"
        "2" -> "ISNA"
        "12" -> "فرنسا (UOIF)"
        "13" -> "تركيا (Diyanet)"
        else -> "طريقة $code"
    }

    private fun enc(v: String): String = java.net.URLEncoder.encode(v, "UTF-8")

    data class PrayerResult(val timings: Map<String, String>, val hijriLabel: String, val locationLabel: String)
    data class NextPrayer(val key: String, val timeStr: String, val target: Calendar, val tomorrow: Boolean)
}
