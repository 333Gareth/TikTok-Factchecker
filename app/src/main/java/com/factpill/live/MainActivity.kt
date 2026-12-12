package com.factpill.live

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.TextUtils
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var tvOverlayStatus: TextView
    private lateinit var tvAccessibilityStatus: TextView
    private lateinit var tvMicStatus: TextView
    private lateinit var etGeminiKey: EditText
    private lateinit var llReceiptsContainer: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvOverlayStatus = findViewById(R.id.tvOverlayStatus)
        tvAccessibilityStatus = findViewById(R.id.tvAccessibilityStatus)
        tvMicStatus = findViewById(R.id.tvMicStatus)
        etGeminiKey = findViewById(R.id.etGeminiKey)
        llReceiptsContainer = findViewById(R.id.llReceiptsContainer)

        etGeminiKey.setText(ChatBuffer.getApiKey(this))

        findViewById<Button>(R.id.btnGrantOverlay).setOnClickListener {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
        }

        findViewById<Button>(R.id.btnGrantAccessibility).setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        findViewById<Button>(R.id.btnGrantMic).setOnClickListener {
            val perms = mutableListOf(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                perms.add(Manifest.permission.POST_NOTIFICATIONS)
            }
            ActivityCompat.requestPermissions(this, perms.toTypedArray(), 200)
        }

        findViewById<Button>(R.id.btnTogglePill).setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "Please enable Overlay Permission first", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val intent = Intent(this, FloatingPillService::class.java)
            ContextCompat.startForegroundService(this, intent)
            Toast.makeText(this, "FactPill launched! Open TikTok Live.", Toast.LENGTH_SHORT).show()
        }

        findViewById<Button>(R.id.btnStopPill).setOnClickListener {
            stopService(Intent(this, FloatingPillService::class.java))
            Toast.makeText(this, "FactPill stopped", Toast.LENGTH_SHORT).show()
        }

        findViewById<Button>(R.id.btnSaveKey).setOnClickListener {
            ChatBuffer.saveApiKey(this, etGeminiKey.text.toString())
            Toast.makeText(this, "API key saved", Toast.LENGTH_SHORT).show()
        }

        findViewById<TextView>(R.id.btnClearReceipts).setOnClickListener {
            ChatBuffer.clearReceipts(this)
            renderReceipts()
        }
    }

    override fun onResume() {
        super.onResume()
        refreshPermissionStatus()
        renderReceipts()
    }

    private fun refreshPermissionStatus() {
        val overlayOk = Settings.canDrawOverlays(this)
        tvOverlayStatus.text = if (overlayOk) "✓ Overlay Permission: Granted" else "✗ Overlay Permission: Needed"
        tvOverlayStatus.setTextColor(getColor(if (overlayOk) R.color.accent_green else R.color.accent_pink))

        val accOk = isAccessibilityEnabled()
        tvAccessibilityStatus.text = if (accOk) "✓ TikTok Chat Reader: Active" else "✗ TikTok Chat Reader: Off"
        tvAccessibilityStatus.setTextColor(getColor(if (accOk) R.color.accent_green else R.color.accent_amber))

        val micOk = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        tvMicStatus.text = if (micOk) "✓ Mic Audio Capture: Granted" else "✗ Mic Audio Capture: Needed"
        tvMicStatus.setTextColor(getColor(if (micOk) R.color.accent_green else R.color.accent_amber))
    }

    private fun isAccessibilityEnabled(): Boolean {
        val expected = "$packageName/${TikTokChatAccessibilityService::class.java.canonicalName}"
        val enabledServices = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        val splitter = TextUtils.SimpleStringSplitter(':')
        splitter.setString(enabledServices)
        while (splitter.hasNext()) {
            if (splitter.next().equals(expected, ignoreCase = true)) return true
        }
        return false
    }

    private fun renderReceipts() {
        llReceiptsContainer.removeAllViews()
        val receipts = ChatBuffer.getSavedReceipts(this)
        if (receipts.isEmpty()) {
            val tv = TextView(this).apply {
                text = "No saved receipts yet. Tap 'Save' on any fact-check result to store it here."
                setTextColor(getColor(R.color.text_secondary))
                textSize = 12f
            }
            llReceiptsContainer.addView(tv)
            return
        }

        receipts.forEach { text ->
            val tv = TextView(this).apply {
                this.text = text
                setTextColor(getColor(R.color.text_primary))
                textSize = 12f
                setBackgroundResource(R.drawable.bg_claim_item)
                setPadding(24, 18, 24, 18)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = 14
                }
                setOnClickListener {
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("FactPill Receipt", text))
                    Toast.makeText(this@MainActivity, "Receipt copied!", Toast.LENGTH_SHORT).show()
                }
            }
            llReceiptsContainer.addView(tv)
        }
    }
}
