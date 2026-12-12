package com.factpill.live

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.math.abs

class FloatingPillService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var overlayView: View
    private lateinit var params: WindowManager.LayoutParams

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var speechRecognizer: SpeechRecognizer? = null
    private var isListening = false
    private var lastReceipt: String = ""

    private lateinit var pillCollapsed: View
    private lateinit var panelExpanded: View
    private lateinit var tvClaimBadge: TextView
    private lateinit var llChatClaims: LinearLayout
    private lateinit var resultContainer: View
    private lateinit var tvVerdictLabel: TextView
    private lateinit var tvReceiptText: TextView
    private lateinit var etManualClaim: EditText
    private lateinit var btnListenAudio: Button

    private val chatListener: () -> Unit = {
        serviceScope.launch {
            refreshChatFeed()
        }
    }

    override fun onCreate() {
        super.onCreate()
        startForegroundCompat()
        setupOverlay()
        ChatBuffer.addListener(chatListener)
    }

    private fun startForegroundCompat() {
        val channelId = "factpill_overlay_channel"
        val channel = NotificationChannel(
            channelId,
            "FactPill Live Overlay",
            NotificationManager.IMPORTANCE_LOW
        )
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(channel)

        val openIntent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this, 0, openIntent, PendingIntent.FLAG_IMMUTABLE
        )

        val notification: Notification = NotificationCompat.Builder(this, channelId)
            .setContentTitle("FactPill Live is Active")
            .setContentText("Floating over screen. Tap to open settings.")
            .setSmallIcon(R.drawable.ic_fact_pill)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(101, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(101, notification)
        }
    }

    private fun setupOverlay() {
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        overlayView = LayoutInflater.from(this).inflate(R.layout.layout_floating_pill, null)

        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 24
            y = 220
        }

        pillCollapsed = overlayView.findViewById(R.id.pillCollapsed)
        panelExpanded = overlayView.findViewById(R.id.panelExpanded)
        tvClaimBadge = overlayView.findViewById(R.id.tvClaimBadge)
        llChatClaims = overlayView.findViewById(R.id.llChatClaims)
        resultContainer = overlayView.findViewById(R.id.resultContainer)
        tvVerdictLabel = overlayView.findViewById(R.id.tvVerdictLabel)
        tvReceiptText = overlayView.findViewById(R.id.tvReceiptText)
        etManualClaim = overlayView.findViewById(R.id.etManualClaim)
        btnListenAudio = overlayView.findViewById(R.id.btnListenAudio)

        val panelHeader = overlayView.findViewById<View>(R.id.panelHeader)
        val btnCollapse = overlayView.findViewById<View>(R.id.btnCollapse)
        val btnCheckManual = overlayView.findViewById<Button>(R.id.btnCheckManual)
        val btnFallacyCheck = overlayView.findViewById<Button>(R.id.btnFallacyCheck)
        val btnCopyReceipt = overlayView.findViewById<Button>(R.id.btnCopyReceipt)
        val btnSaveReceipt = overlayView.findViewById<Button>(R.id.btnSaveReceipt)

        attachDragListener(pillCollapsed, onClick = { expandPanel() })
        attachDragListener(panelHeader, onClick = null)

        btnCollapse.setOnClickListener { collapsePanel() }

        btnCheckManual.setOnClickListener {
            val claim = etManualClaim.text.toString().trim()
            if (claim.isNotEmpty()) {
                runFactCheck(claim, fallacyMode = false)
            } else {
                Toast.makeText(this, "Enter or tap a claim first", Toast.LENGTH_SHORT).show()
            }
        }

        btnFallacyCheck.setOnClickListener {
            val claim = etManualClaim.text.toString().trim()
                .ifEmpty { ChatBuffer.getComments().firstOrNull()?.text ?: "" }
            if (claim.isNotEmpty()) {
                runFactCheck(claim, fallacyMode = true)
            } else {
                Toast.makeText(this, "Listen to audio or type a quote first", Toast.LENGTH_SHORT).show()
            }
        }

        btnListenAudio.setOnClickListener {
            if (isListening) stopListening() else startListening()
        }

        btnCopyReceipt.setOnClickListener {
            if (lastReceipt.isNotEmpty()) {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("FactPill Receipt", lastReceipt))
                Toast.makeText(this, "Copied! Paste into TikTok chat", Toast.LENGTH_SHORT).show()
            }
        }

        btnSaveReceipt.setOnClickListener {
            if (lastReceipt.isNotEmpty()) {
                ChatBuffer.saveReceipt(this, lastReceipt)
                Toast.makeText(this, "Saved to Receipts Vault", Toast.LENGTH_SHORT).show()
            }
        }

        windowManager.addView(overlayView, params)
        refreshChatFeed()
    }

    private fun attachDragListener(target: View, onClick: (() -> Unit)?) {
        var initialX = 0
        var initialY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false

        target.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (abs(dx) > 10 || abs(dy) > 10) moved = true
                    params.x = initialX + dx
                    params.y = initialY + dy
                    windowManager.updateViewLayout(overlayView, params)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) onClick?.invoke()
                    true
                }
                else -> false
            }
        }
    }

    private fun expandPanel() {
        pillCollapsed.visibility = View.GONE
        panelExpanded.visibility = View.VISIBLE
        params.flags = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        windowManager.updateViewLayout(overlayView, params)
        refreshChatFeed()
    }

    private fun collapsePanel() {
        stopListening()
        panelExpanded.visibility = View.GONE
        pillCollapsed.visibility = View.VISIBLE
        params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        windowManager.updateViewLayout(overlayView, params)
    }

    private fun startListening() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            Toast.makeText(this, "Speech recognition not available on this device", Toast.LENGTH_SHORT).show()
            return
        }

        speechRecognizer?.destroy()
        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(p0: Bundle?) {
                    isListening = true
                    btnListenAudio.text = "⏹ Listening..."
                }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(p0: Float) {}
                override fun onBufferReceived(p0: ByteArray?) {}
                override fun onEndOfSpeech() {
                    isListening = false
                    btnListenAudio.text = "🎙 Listen Live"
                }
                override fun onError(error: Int) {
                    isListening = false
                    btnListenAudio.text = "🎙 Listen Live"
                    Toast.makeText(this@FloatingPillService, "Audio capture stopped (code $error)", Toast.LENGTH_SHORT).show()
                }
                override fun onResults(results: Bundle?) {
                    isListening = false
                    btnListenAudio.text = "🎙 Listen Live"
                    val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    if (!spoken.isNullOrBlank()) {
                        etManualClaim.setText(spoken)
                        runFactCheck(spoken, fallacyMode = false)
                    }
                }
                override fun onPartialResults(partial: Bundle?) {
                    val snippet = partial?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    if (!snippet.isNullOrBlank()) {
                        etManualClaim.setText(snippet)
                    }
                }
                override fun onEvent(p0: Int, p1: Bundle?) {}
            })
        }

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        speechRecognizer?.startListening(intent)
    }

    private fun stopListening() {
        isListening = false
        btnListenAudio.text = "🎙 Listen Live"
        speechRecognizer?.stopListening()
    }

    private fun runFactCheck(claim: String, fallacyMode: Boolean) {
        resultContainer.visibility = View.VISIBLE
        tvVerdictLabel.text = if (fallacyMode) "ANALYZING FALLACY..." else "CHECKING CLAIM..."
        tvReceiptText.text = "\"${claim.take(90)}\""
        lastReceipt = ""

        serviceScope.launch {
            val res = FactCheckEngine.verifyClaim(this@FloatingPillService, claim, fallacyMode)
            tvVerdictLabel.text = if (res.isProMode) "${res.verdict} • AI WEB" else "${res.verdict} • FREE"
            tvReceiptText.text = res.receipt
            lastReceipt = res.receipt
        }
    }

    private fun refreshChatFeed() {
        val comments = ChatBuffer.getComments()
        val claimCount = ChatBuffer.getClaimCount()

        if (claimCount > 0) {
            tvClaimBadge.text = claimCount.toString()
            tvClaimBadge.visibility = View.VISIBLE
        } else {
            tvClaimBadge.visibility = View.GONE
        }

        llChatClaims.removeAllViews()
        if (comments.isEmpty()) {
            val emptyTv = TextView(this).apply {
                text = "Open a TikTok Live to capture comments automatically..."
                setTextColor(getColor(R.color.text_secondary))
                textSize = 11f
                setPadding(12, 12, 12, 12)
            }
            llChatClaims.addView(emptyTv)
            return
        }

        comments.forEach { item ->
            val tv = TextView(this).apply {
                text = if (item.isLikelyClaim) "⚡ ${item.text}" else item.text
                setTextColor(
                    if (item.isLikelyClaim) getColor(R.color.accent_amber)
                    else getColor(R.color.text_primary)
                )
                textSize = 12f
                setBackgroundResource(R.drawable.bg_claim_item)
                setPadding(18, 12, 18, 12)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = 8
                }
                setOnClickListener {
                    etManualClaim.setText(item.text)
                    runFactCheck(item.text, fallacyMode = false)
                }
            }
            llChatClaims.addView(tv)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        ChatBuffer.removeListener(chatListener)
        speechRecognizer?.destroy()
        serviceScope.cancel()
        if (::overlayView.isInitialized) {
            windowManager.removeView(overlayView)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
