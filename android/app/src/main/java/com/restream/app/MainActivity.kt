package com.restream.app

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.*
import kotlin.concurrent.thread

/** Single-screen, programmatic UI (no UI framework) to keep the app tiny and fast. */
class MainActivity : Activity() {
    private val ui = Handler(Looper.getMainLooper())
    private val prefs by lazy { getSharedPreferences("rs", Context.MODE_PRIVATE) }
    private var dests: List<Api.Dest> = emptyList()

    private lateinit var server: EditText
    private lateinit var email: EditText
    private lateinit var pass: EditText
    private lateinit var authBox: LinearLayout
    private lateinit var mainBox: LinearLayout
    private lateinit var spinner: Spinner
    private lateinit var status: TextView
    private lateinit var info: TextView

    private val poll = object : Runnable {
        override fun run() {
            val s = prefs.getString("status", "Offline") ?: "Offline"
            val kbps = prefs.getLong("bitrate", 0) * 8 / 1000
            status.text = "Status: $s" + if (s == "LIVE") "  •  $kbps kbps" else ""
            ui.postDelayed(this, 1000)
        }
    }

    private fun tv(t: String, size: Float = 14f) = TextView(this).apply { text = t; textSize = size; setPadding(0, 12, 0, 4) }
    private fun et(hint: String, pw: Boolean = false) = EditText(this).apply {
        this.hint = hint; setSingleLine()
        if (pw) inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
    }
    private fun btn(t: String, f: () -> Unit) = Button(this).apply { text = t; setOnClickListener { f() } }
    private fun toast(m: String) = ui.post { Toast.makeText(this, m, Toast.LENGTH_LONG).show() }
    private fun base() = server.text.toString().trim()
    private fun token() = prefs.getString("token", null)

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(40, 60, 40, 40) }
        root.addView(tv("RESTREAM", 26f).apply { gravity = Gravity.CENTER })
        status = tv("Status: Offline"); root.addView(status)
        info = tv(""); root.addView(info)

        authBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        server = et("API server (https://….onrender.com)").apply { setText(prefs.getString("server", "")) }
        email = et("Email"); pass = et("Password", true)
        authBox.addView(server); authBox.addView(email); authBox.addView(pass)
        authBox.addView(btn("Log in") { doAuth("login") })
        authBox.addView(btn("Register") { doAuth("register") })
        root.addView(authBox)

        mainBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        spinner = Spinner(this)
        mainBox.addView(tv("Destination")); mainBox.addView(spinner)
        mainBox.addView(btn("▶  GO LIVE (stream my screen)") { goLive() })
        mainBox.addView(btn("■  Stop") {
            startService(Intent(this, StreamService::class.java).setAction(StreamService.ACTION_STOP))
        })
        mainBox.addView(tv("Add destination"))
        val dn = et("Name (e.g. Twitch)")
        val du = et("RTMP URL (rtmp://live.twitch.tv/app)")
        val dk = et("Stream key", true)
        mainBox.addView(dn); mainBox.addView(du); mainBox.addView(dk)
        mainBox.addView(btn("Save destination") {
            thread {
                try {
                    Api.addDestination(base(), token()!!, dn.text.toString(), du.text.toString(), dk.text.toString())
                    ui.post { dn.setText(""); du.setText(""); dk.setText("") }
                    loadDests()
                } catch (e: Exception) { toast(e.message ?: "Error") }
            }
        })
        mainBox.addView(btn("Log out") { prefs.edit().remove("token").apply(); showState() })
        root.addView(mainBox)

        setContentView(ScrollView(this).apply { addView(root) })
        showState()
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
    }

    override fun onResume() { super.onResume(); ui.post(poll) }
    override fun onPause() { super.onPause(); ui.removeCallbacks(poll) }

    private fun showState() {
        val logged = token() != null
        authBox.visibility = if (logged) View.GONE else View.VISIBLE
        mainBox.visibility = if (logged) View.VISIBLE else View.GONE
        if (logged) loadDests()
    }

    private fun doAuth(kind: String) {
        prefs.edit().putString("server", base()).apply()
        thread {
            try {
                val t = Api.auth(base(), kind, email.text.toString().trim(), pass.text.toString())
                prefs.edit().putString("token", t).apply()
                ui.post { showState() }
            } catch (e: Exception) { toast(e.message ?: "Network error") }
        }
    }

    private fun loadDests() = thread {
        try {
            dests = Api.destinations(base(), token()!!)
            ui.post {
                spinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item,
                    dests.map { "${it.name}  (${it.url})" })
                info.text = if (dests.isEmpty()) "Add a destination below first." else ""
            }
        } catch (e: Exception) {
            toast(e.message ?: "Error")
            if (e.message == "Unauthorized") { prefs.edit().remove("token").apply(); ui.post { showState() } }
        }
    }

    private fun goLive() {
        if (dests.isEmpty()) { toast("Add a destination first"); return }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 2); return
        }
        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        startActivityForResult(mpm.createScreenCaptureIntent(), 100)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        if (req != 100 || res != RESULT_OK || data == null) return
        val d = dests[spinner.selectedItemPosition]
        thread {
            try {
                val url = Api.ingestUrl(base(), token()!!, d.id)
                val i = Intent(this, StreamService::class.java)
                    .putExtra("code", res).putExtra("data", data).putExtra("url", url)
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(i) else startService(i)
            } catch (e: Exception) { toast(e.message ?: "Error") }
        }
    }

    override fun onRequestPermissionsResult(r: Int, p: Array<out String>, g: IntArray) {
        super.onRequestPermissionsResult(r, p, g)
        if (r == 2 && g.firstOrNull() == PackageManager.PERMISSION_GRANTED) goLive()
        else if (r == 2) toast("Microphone permission is required")
    }
}
