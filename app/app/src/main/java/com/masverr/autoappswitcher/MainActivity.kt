package com.masverr.autoappswitcher

import android.app.Activity
import android.content.*
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.widget.*

class MainActivity : Activity() {

    private val prefs by lazy {
        getSharedPreferences("rotation", MODE_PRIVATE)
    }

    private val selected = mutableListOf<String>()
    private val checks = linkedMapOf<String, CheckBox>()

    private lateinit var appContainer: LinearLayout
    private lateinit var duration1: EditText
    private lateinit var duration2: EditText

    private lateinit var status: TextView
    private lateinit var active: TextView
    private lateinit var next: TextView
    private lateinit var round: TextView
    private lateinit var countdown: TextView
    private lateinit var count: TextView

    private var receiverRegistered = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(
            context: Context?,
            intent: Intent?
        ) {
            if (intent?.action != RotationAccessibilityService.ACTION_STATUS)
                return

            status.text = "Status: ${intent.getStringExtra("status")}"
            active.text = "Aktif: ${intent.getStringExtra("active")}"
            next.text = "Berikutnya: ${intent.getStringExtra("next")}"
            round.text = "Putaran: ${intent.getIntExtra("round", 0)}"
            countdown.text =
                "Sisa waktu: ${intent.getIntExtra("remaining", 0)} detik"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        selected.addAll(
            prefs.getString("selected_order", "")
                ?.split("\n")
                ?.filter { it.isNotBlank() }
                ?: emptyList()
        )

        val scroll = ScrollView(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
        }

        scroll.addView(root)
        setContentView(scroll)

        root.addView(TextView(this).apply {
            text = "AUTO APP SWITCHER"
            textSize = 25f
            setPadding(0, 10, 0, 5)
        })

        root.addView(TextView(this).apply {
            text = "Owner: Mas Verr"
            textSize = 17f
        })

        root.addView(TextView(this).apply {
            text = "Pilih maksimal 10 aplikasi"
            textSize = 16f
            setPadding(0, 15, 0, 10)
        })

        appContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        root.addView(appContainer)
        loadApps()

        root.addView(TextView(this).apply {
            text = "PENGATURAN DURASI"
            textSize = 19f
            setPadding(0, 20, 0, 8)
        })

        duration1 = createInput(
            "Durasi Putaran 1 (detik)",
            prefs.getInt("duration1", 15).toString()
        )

        duration2 = createInput(
            "Durasi Putaran 2 (detik)",
            prefs.getInt("duration2", 10).toString()
        )

        root.addView(duration1)
        root.addView(duration2)

        root.addView(TextView(this).apply {
            text = "DASHBOARD"
            textSize = 20f
            setPadding(0, 20, 0, 10)
        })

        status = dashboard(root, "Status: Siap")
        active = dashboard(root, "Aktif: -")
        next = dashboard(root, "Berikutnya: -")
        round = dashboard(root, "Putaran: -")
        countdown = dashboard(root, "Sisa waktu: -")

        count = dashboard(
            root,
            "Jumlah aplikasi: ${selected.size}"
        )

        addButton(root, "SIMPAN PENGATURAN") {
            saveSettings()
        }

        addButton(root, "AKTIFKAN ACCESSIBILITY") {
            startActivity(
                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            )
        }

        addButton(root, "START") {
            if (saveSettings()) {
                if (isAccessibilityEnabled()) {
                    sendControl(
                        RotationAccessibilityService.ACTION_START
                    )
                } else {
                    Toast.makeText(
                        this,
                        "Aktifkan Accessibility terlebih dahulu",
                        Toast.LENGTH_LONG
                    ).show()

                    startActivity(
                        Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                    )
                }
            }
        }

        addButton(root, "PAUSE") {
            sendControl(
                RotationAccessibilityService.ACTION_PAUSE
            )
        }

        addButton(root, "RESUME") {
            sendControl(
                RotationAccessibilityService.ACTION_RESUME
            )
        }

        addButton(root, "STOP") {
            sendControl(
                RotationAccessibilityService.ACTION_STOP
            )
        }

        root.addView(TextView(this).apply {
            text = "Auto App Switcher - Mas Verr"
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(0, 25, 0, 10)
        })
    }

    private fun createInput(
        hintText: String,
        value: String
    ): EditText {
        return EditText(this).apply {
            hint = hintText
            setText(value)
            inputType = InputType.TYPE_CLASS_NUMBER
        }
    }

    private fun dashboard(
        root: LinearLayout,
        value: String
    ): TextView {
        return TextView(this).apply {
            text = value
            textSize = 15f
            setPadding(0, 5, 0, 5)
            root.addView(this)
        }
    }

    private fun addButton(
        root: LinearLayout,
        label: String,
        action: () -> Unit
    ) {
        root.addView(Button(this).apply {
            text = label
            isAllCaps = false
            setOnClickListener { action() }
        })
    }

    private fun loadApps() {
        val intent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)

        val apps = packageManager
            .queryIntentActivities(intent, 0)
            .map {
                it.activityInfo.packageName to
                    it.loadLabel(packageManager).toString()
            }
            .distinctBy { it.first }
            .filter { it.first != packageName }
            .sortedBy { it.second.lowercase() }

        apps.forEach { (pkg, label) ->

            val checkbox = CheckBox(this).apply {
                text = label
                isChecked = selected.contains(pkg)

                setOnCheckedChangeListener { _, checked ->

                    if (checked) {
                        if (selected.size >= 10) {
                            isChecked = false
                            Toast.makeText(
                                this@MainActivity,
                                "Maksimal 10 aplikasi",
                                Toast.LENGTH_SHORT
                            ).show()
                        } else if (!selected.contains(pkg)) {
                            selected.add(pkg)
                        }
                    } else {
                        selected.remove(pkg)
                    }

                    refreshOrder()
                }
            }

            checks[pkg] = checkbox
            appContainer.addView(checkbox)
        }

        refreshOrder()
    }

    private fun refreshOrder() {
        while (appContainer.childCount > checks.size) {
            appContainer.removeViewAt(
                appContainer.childCount - 1
            )
        }

        appContainer.addView(TextView(this).apply {
            text = "URUTAN APLIKASI"
            textSize = 17f
            setPadding(0, 12, 0, 5)
        })

        selected.toList().forEachIndexed { index, pkg ->

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }

            row.addView(TextView(this).apply {
                text = "${index + 1}. ${checks[pkg]?.text}"
                textSize = 13f
            }, LinearLayout.LayoutParams(0, -2, 1f))

            fun orderButton(
                label: String,
                enabled: Boolean,
                action: () -> Unit
            ) {
                row.addView(Button(this@MainActivity).apply {
                    text = label
                    isAllCaps = false
                    isEnabled = enabled
                    setOnClickListener { action() }
                })
            }

            orderButton("↑", index > 0) {
                java.util.Collections.swap(
                    selected, index, index - 1
                )
                refreshOrder()
            }

            orderButton("↓", index < selected.lastIndex) {
                java.util.Collections.swap(
                    selected, index, index + 1
                )
                refreshOrder()
            }

            orderButton("X", true) {
                selected.remove(pkg)
                checks[pkg]?.isChecked = false
                refreshOrder()
            }

            appContainer.addView(row)
        }

        count.text = "Jumlah aplikasi: ${selected.size}"
    }

    private fun saveSettings(): Boolean {
        val d1 = duration1.text.toString().toIntOrNull()
        val d2 = duration2.text.toString().toIntOrNull()

        if (selected.isEmpty() || selected.size > 10) {
            toast("Pilih 1 sampai 10 aplikasi")
            return false
        }

        if (d1 == null || d2 == null || d1 < 1 || d2 < 1) {
            toast("Durasi minimal 1 detik")
            return false
        }

        prefs.edit()
            .putString("selected_order", selected.joinToString("\n"))
            .putInt("duration1", d1)
            .putInt("duration2", d2)
            .apply()

        toast("Pengaturan tersimpan")
        return true
    }

    private fun isAccessibilityEnabled(): Boolean {
        val expected =
            "$packageName/${RotationAccessibilityService::class.java.name}"

        val enabled = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false

        return enabled.split(":").any {
            it.equals(expected, true)
        }
    }

    private fun sendControl(action: String) {
        sendBroadcast(
            Intent(action).setPackage(packageName)
        )
    }

    private fun toast(message: String) {
        Toast.makeText(
            this,
            message,
            Toast.LENGTH_SHORT
        ).show()
    }

    override fun onResume() {
        super.onResume()

        if (!receiverRegistered) {
            val filter = IntentFilter(
                RotationAccessibilityService.ACTION_STATUS
            )

            if (android.os.Build.VERSION.SDK_INT >= 33) {
                registerReceiver(
                    receiver,
                    filter,
                    RECEIVER_NOT_EXPORTED
                )
            } else {
                registerReceiver(receiver, filter)
            }

            receiverRegistered = true
        }
    }

    override fun onPause() {
        if (receiverRegistered) {
            unregisterReceiver(receiver)
            receiverRegistered = false
        }

        super.onPause()
    }
}
