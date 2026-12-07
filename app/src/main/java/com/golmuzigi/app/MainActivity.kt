package com.golmuzigi.app

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

class MainActivity : Activity() {

    // ---------- Veri ----------
    data class Track(
        var uri: String,
        var fileName: String,
        var name: String,
        var startSec: Int = 0,
        var durSec: Int = 10,
        var lengthSec: Int = 0,
        var goals: Int = 0
    )

    private val tracks = mutableListOf<Track>()
    private var selected = 0

    private val tr = Locale("tr", "TR")
    private val triggerWords = listOf("çal", "cal", "gol", "goal", "gool", "goool")

    // ---------- Durum ----------
    private val handler = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var recognizer: SpeechRecognizer? = null
    private var voiceOn = false
    private var triggeredThisRound = false

    // ---------- Görünümler ----------
    private lateinit var status: TextView
    private lateinit var golBtn: Button
    private lateinit var voiceBtn: Button
    private lateinit var listBox: LinearLayout
    private lateinit var scoreText: TextView

    private val GREEN = Color.parseColor("#1F7A3A")
    private val BOARD = Color.parseColor("#0B0F0C")
    private val YELLOW = Color.parseColor("#FFD400")
    private val RED = Color.parseColor("#E8261C")

    companion object {
        private const val REQ_PICK = 10
        private const val REQ_MIC = 11
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        loadData()
        buildUi()
        renderList()
    }

    // =====================================================
    //  ARAYÜZ
    // =====================================================
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat()
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(20), dp(16), dp(32))
        }

        // Skor tabelası
        val board = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = rounded(BOARD, 22)
            setPadding(dp(16), dp(18), dp(16), dp(20))
        }
        board.addView(TextView(this).apply {
            text = "GOL MÜZİĞİ"
            setTextColor(YELLOW); textSize = 30f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            gravity = Gravity.CENTER
        })
        status = TextView(this).apply {
            text = "Müzik ekle, gol olunca butona bas ya da \"çal\" de"
            setTextColor(Color.parseColor("#B9C7BD")); textSize = 15f
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, dp(14))
        }
        board.addView(status)

        golBtn = Button(this).apply {
            text = "GOL!"
            setTextColor(Color.WHITE); textSize = 52f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(RED) }
            setOnClickListener { playGoal(null) }
        }
        board.addView(golBtn, LinearLayout.LayoutParams(dp(230), dp(230)))

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
            setPadding(0, dp(14), 0, 0)
        }
        voiceBtn = Button(this).apply {
            setOnClickListener { toggleVoice() }
            setTextColor(Color.BLACK); textSize = 15f
            background = rounded(YELLOW, 24)
            setPadding(dp(16), 0, dp(16), 0)
        }
        updateVoiceBtn()
        val stopBtn = Button(this).apply {
            text = "Durdur"; setTextColor(Color.WHITE); textSize = 15f
            background = rounded(Color.parseColor("#3A463E"), 24)
            setOnClickListener { stopMusic() }
        }
        row.addView(voiceBtn, LinearLayout.LayoutParams(0, dp(50), 1.4f).apply { marginEnd = dp(8) })
        row.addView(stopBtn, LinearLayout.LayoutParams(0, dp(50), 1f))
        board.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        scoreText = TextView(this).apply {
            setTextColor(YELLOW); textSize = 16f; gravity = Gravity.CENTER
            setPadding(0, dp(14), 0, 0)
        }
        board.addView(scoreText)
        root.addView(board)

        // Oyuncu listesi
        root.addView(TextView(this).apply {
            text = "Oyuncular ve müzikleri"
            setTextColor(Color.WHITE); textSize = 22f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setPadding(0, dp(20), 0, dp(10))
        })
        listBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(listBox)

        root.addView(Button(this).apply {
            text = "+ Müzik ekle"
            setTextColor(Color.BLACK); textSize = 18f
            background = rounded(YELLOW, 14)
            setOnClickListener { pickAudio() }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(56)).apply { topMargin = dp(6) })

        root.addView(TextView(this).apply {
            text = "İpucu: Sesli komutta oyuncunun adını da söylerseniz (ör. \"gol Ahmet\") onun müziği çalar. Sadece \"çal\" ya da \"gol\" derseniz seçili oyuncunun müziği çalar."
            setTextColor(Color.parseColor("#D6ECD9")); textSize = 14f
            setPadding(0, dp(14), 0, 0)
        })

        val scroll = ScrollView(this).apply {
            setBackgroundColor(GREEN)
            addView(root)
        }
        setContentView(scroll)
    }

    private fun renderList() {
        listBox.removeAllViews()
        if (tracks.isEmpty()) {
            listBox.addView(TextView(this).apply {
                text = "Henüz müzik yok. Aşağıdaki sarı butondan bir şarkı ekleyin."
                setTextColor(Color.WHITE); textSize = 15f; gravity = Gravity.CENTER
                background = rounded(Color.parseColor("#33000000"), 14)
                setPadding(dp(16), dp(16), dp(16), dp(16))
            })
        }
        tracks.forEachIndexed { i, t -> listBox.addView(trackCard(i, t)) }
        updateScore()
    }

    private fun trackCard(i: Int, t: Track): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(Color.WHITE); cornerRadius = dp(16).toFloat()
                if (i == selected) setStroke(dp(4), YELLOW)
            }
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }

        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val nameEdit = EditText(this).apply {
            setText(t.name); textSize = 18f; setSingleLine()
            setTextColor(Color.parseColor("#13261A"))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    t.name = s?.toString()?.ifBlank { "Oyuncu" } ?: "Oyuncu"
                    saveData(); updateScore()
                }
            })
        }
        top.addView(nameEdit, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(Button(this).apply {
            text = if (i == selected) "Seçili" else "Seç"
            background = rounded(YELLOW, 10); setTextColor(Color.BLACK)
            setOnClickListener { selected = i; saveData(); renderList() }
        }, LinearLayout.LayoutParams(dp(80), dp(46)).apply { marginStart = dp(6) })
        top.addView(Button(this).apply {
            text = "Sil"
            background = rounded(Color.parseColor("#E4ECE6"), 10); setTextColor(Color.BLACK)
            setOnClickListener {
                tracks.removeAt(i)
                if (selected >= tracks.size) selected = (tracks.size - 1).coerceAtLeast(0)
                saveData(); renderList()
            }
        }, LinearLayout.LayoutParams(dp(64), dp(46)).apply { marginStart = dp(6) })
        card.addView(top)

        card.addView(TextView(this).apply {
            text = t.fileName + if (t.lengthSec > 0) " · " + fmt(t.lengthSec) else ""
            setTextColor(Color.GRAY); textSize = 13f
        })

        // Başlangıç saniyesi
        val startLbl = label("Başlangıç: ${fmt(t.startSec)}")
        card.addView(startLbl)
        card.addView(SeekBar(this).apply {
            max = (if (t.lengthSec > 1) t.lengthSec - 1 else 300)
            progress = t.startSec
            setOnSeekBarChangeListener(simpleSeek { v -> t.startSec = v; startLbl.text = "Başlangıç: ${fmt(v)}" })
        })

        // Süre
        val durLbl = label("Süre: ${t.durSec} sn")
        card.addView(durLbl)
        card.addView(SeekBar(this).apply {
            max = 27 // 3..30 sn
            progress = t.durSec - 3
            setOnSeekBarChangeListener(simpleSeek { v -> t.durSec = v + 3; durLbl.text = "Süre: ${t.durSec} sn" })
        })

        // Dene butonu
        card.addView(Button(this).apply {
            text = "Dene"
            background = rounded(GREEN, 10); setTextColor(Color.WHITE)
            setOnClickListener { playTrack(t, countGoal = false) }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44)).apply { topMargin = dp(6) })

        return card
    }

    private fun label(s: String) = TextView(this).apply {
        text = s; setTextColor(Color.parseColor("#13261A")); textSize = 14f
        typeface = Typeface.DEFAULT_BOLD; setPadding(0, dp(8), 0, 0)
    }

    private fun simpleSeek(onChange: (Int) -> Unit) = object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) { if (fromUser) onChange(p) }
        override fun onStartTrackingTouch(sb: SeekBar?) {}
        override fun onStopTrackingTouch(sb: SeekBar?) { saveData() }
    }

    private fun updateScore() {
        scoreText.text = tracks.joinToString("   ") { "${it.name}: ${it.goals}" }
        golBtn.contentDescription = "Gol müziğini çal"
    }

    private fun fmt(s: Int) = "%d:%02d".format(s / 60, s % 60)

    // =====================================================
    //  MÜZİK EKLEME
    // =====================================================
    private fun pickAudio() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "audio/*"
        }
        startActivityForResult(i, REQ_PICK)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_PICK || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        try {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: Exception) { }

        var fileName = "müzik"
        contentResolver.query(uri, null, null, null, null)?.use { c ->
            val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && c.moveToFirst()) fileName = c.getString(idx)
        }
        var len = 0
        try {
            MediaMetadataRetriever().apply {
                setDataSource(this@MainActivity, uri)
                len = ((extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) / 1000).toInt()
                release()
            }
        } catch (_: Exception) { }

        tracks.add(Track(uri.toString(), fileName, "Oyuncu ${tracks.size + 1}", lengthSec = len))
        if (tracks.size == 1) selected = 0
        saveData(); renderList()
    }

    // =====================================================
    //  ÇALMA
    // =====================================================
    private fun playGoal(spoken: String?) {
        if (tracks.isEmpty()) { pickAudio(); return }
        var t = tracks.getOrNull(selected) ?: tracks[0]
        if (spoken != null) {
            tracks.firstOrNull { spoken.contains(it.name.lowercase(tr)) }?.let { t = it }
        }
        playTrack(t, countGoal = true)
    }

    private fun playTrack(t: Track, countGoal: Boolean) {
        stopMusic(restartVoice = false)
        stopListening() // müzik çalarken mikrofon kendi müziğini duymasın

        try {
            val mp = MediaPlayer()
            mp.setDataSource(this, Uri.parse(t.uri))
            mp.prepare()
            mp.seekTo(t.startSec * 1000)
            mp.setVolume(1f, 1f)
            mp.start()
            player = mp
        } catch (e: Exception) {
            status.text = "Müzik açılamadı. Dosyayı silip tekrar ekleyin."
            restartVoiceIfOn()
            return
        }

        if (countGoal) { t.goals++; saveData(); updateScore() }
        status.text = if (countGoal) "GOOOL! ${t.name}" else "Deneniyor: ${t.name}"
        status.setTextColor(YELLOW)

        val ms = t.durSec * 1000L
        // son 1 saniyede sesi kıs
        for (step in 1..10) {
            handler.postDelayed({
                val v = 1f - step / 10f
                try { player?.setVolume(v, v) } catch (_: Exception) {}
            }, ms - 1000L + step * 100L)
        }
        handler.postDelayed({ stopMusic() }, ms + 50)
    }

    private fun stopMusic(restartVoice: Boolean = true) {
        handler.removeCallbacksAndMessages(null)
        player?.let { try { it.stop() } catch (_: Exception) {}; it.release() }
        player = null
        status.text = if (voiceOn) "Dinliyorum… \"çal\" ya da \"gol\" de" else "Hazır. Gol olunca butona bas"
        status.setTextColor(Color.parseColor("#B9C7BD"))
        if (restartVoice) restartVoiceIfOn()
    }

    // =====================================================
    //  SESLİ KOMUT
    // =====================================================
    private fun toggleVoice() {
        if (!voiceOn) {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_MIC)
                return
            }
            if (!SpeechRecognizer.isRecognitionAvailable(this)) {
                Toast.makeText(this, "Bu telefonda ses tanıma yok (Google uygulaması gerekli)", Toast.LENGTH_LONG).show()
                return
            }
            voiceOn = true
            startListening()
        } else {
            voiceOn = false
            stopListening()
        }
        updateVoiceBtn()
        if (player == null) stopMusic(restartVoice = false)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_MIC && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) toggleVoice()
        else if (requestCode == REQ_MIC) Toast.makeText(this, "Sesli komut için mikrofon izni gerekli", Toast.LENGTH_LONG).show()
    }

    private fun updateVoiceBtn() {
        voiceBtn.text = if (voiceOn) "🎤 Sesli komut: AÇIK" else "🎤 Sesli komut: KAPALI"
        voiceBtn.background = rounded(if (voiceOn) YELLOW else Color.parseColor("#C9D6CC"), 24)
    }

    private fun startListening() {
        if (!voiceOn || player != null) return
        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
                setRecognitionListener(listener)
            }
        }
        triggeredThisRound = false
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "tr-TR")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
        }
        try { recognizer?.startListening(intent) } catch (_: Exception) { scheduleRestart(800) }
    }

    private fun stopListening() {
        handler.removeCallbacks(restartRunnable)
        try { recognizer?.cancel() } catch (_: Exception) {}
    }

    private val restartRunnable = Runnable { startListening() }
    private fun scheduleRestart(delay: Long) {
        handler.removeCallbacks(restartRunnable)
        handler.postDelayed(restartRunnable, delay)
    }
    private fun restartVoiceIfOn() { if (voiceOn) scheduleRestart(400) }

    private fun handleSpeech(list: List<String>?): Boolean {
        if (triggeredThisRound || list == null) return false
        for (raw in list) {
            val s = raw.lowercase(tr)
            val words = s.split(Regex("[^\\p{L}]+"))
            if (words.any { it in triggerWords }) {
                triggeredThisRound = true
                playGoal(s)
                return true
            }
        }
        return false
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onEvent(eventType: Int, params: Bundle?) {}

        override fun onPartialResults(partialResults: Bundle?) {
            handleSpeech(partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION))
        }

        override fun onResults(results: Bundle?) {
            val played = handleSpeech(results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION))
            if (!played && !triggeredThisRound) scheduleRestart(250)
        }

        override fun onError(error: Int) {
            if (player != null || triggeredThisRound) return
            if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY || error == SpeechRecognizer.ERROR_CLIENT) {
                recognizer?.destroy(); recognizer = null
                scheduleRestart(1000)
            } else {
                scheduleRestart(300)
            }
        }
    }

    // =====================================================
    //  KAYIT
    // =====================================================
    private fun saveData() {
        val arr = JSONArray()
        tracks.forEach {
            arr.put(JSONObject().apply {
                put("uri", it.uri); put("file", it.fileName); put("name", it.name)
                put("start", it.startSec); put("dur", it.durSec); put("len", it.lengthSec); put("goals", it.goals)
            })
        }
        getSharedPreferences("gol", MODE_PRIVATE).edit()
            .putString("tracks", arr.toString()).putInt("sel", selected).apply()
    }

    private fun loadData() {
        val p = getSharedPreferences("gol", MODE_PRIVATE)
        try {
            val arr = JSONArray(p.getString("tracks", "[]"))
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                tracks.add(Track(
                    o.getString("uri"), o.optString("file"), o.optString("name", "Oyuncu"),
                    o.optInt("start"), o.optInt("dur", 10), o.optInt("len"), o.optInt("goals")
                ))
            }
        } catch (_: Exception) { }
        selected = p.getInt("sel", 0).coerceIn(0, (tracks.size - 1).coerceAtLeast(0))
    }

    override fun onPause() {
        super.onPause()
        stopListening()
    }

    override fun onResume() {
        super.onResume()
        restartVoiceIfOn()
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacksAndMessages(null)
        player?.release(); player = null
        recognizer?.destroy(); recognizer = null
    }
}
