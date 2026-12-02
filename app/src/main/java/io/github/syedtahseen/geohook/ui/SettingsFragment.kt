package io.github.syedtahseen.geohook.ui


import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.text.method.DigitsKeyListener
import android.view.View
import android.widget.EditText
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import io.github.syedtahseen.geohook.ui.viewmodel.MainViewModel
import io.github.syedtahseen.geohook.utils.BackupManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.appcompat.app.AppCompatDelegate
import androidx.preference.ListPreference
import androidx.preference.EditTextPreference
import androidx.preference.Preference
import androidx.preference.PreferenceDataStore
import androidx.preference.PreferenceFragmentCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.github.syedtahseen.geohook.utils.ext.showStyled
import io.github.syedtahseen.geohook.R
import io.github.syedtahseen.geohook.utils.JoystickService
import io.github.syedtahseen.geohook.utils.PrefKeys
import io.github.syedtahseen.geohook.utils.PrefManager
import io.github.syedtahseen.geohook.utils.ext.PendingMessage
import io.github.syedtahseen.geohook.utils.ext.showAboutDialog
import io.github.syedtahseen.geohook.utils.ext.showToast

class SettingsFragment : PreferenceFragmentCompat() {

    private val viewModel by lazy { ViewModelProvider(requireActivity())[MainViewModel::class.java] }

    private val exportLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri -> if (uri != null) writeBackup(uri) }

    private val importLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) confirmRestore(uri) }

    private fun writeBackup(uri: Uri) {
        viewLifecycleOwner.lifecycleScope.launch {
            val ok = runCatching {
                val json = viewModel.exportBackup()
                withContext(Dispatchers.IO) {
                    requireContext().contentResolver.openOutputStream(uri, "wt")!!.use {
                        it.write(json.toByteArray(Charsets.UTF_8))
                    }
                }
            }.isSuccess
            requireContext().showToast(getString(if (ok) R.string.backup_saved else R.string.backup_failed))
        }
    }

    private fun confirmRestore(uri: Uri) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.backup_restore_title)
            .setMessage(R.string.backup_restore_message)
            .setPositiveButton(R.string.backup_restore) { _, _ -> readBackup(uri) }
            .setNegativeButton(R.string.dialog_button_cancel, null)
            .showStyled()
    }

    private fun readBackup(uri: Uri) {
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val text = withContext(Dispatchers.IO) {
                    requireContext().contentResolver.openInputStream(uri)!!.use {
                        it.readBytes().toString(Charsets.UTF_8)
                    }
                }
                val count = viewModel.importBackup(text)
                AppCompatDelegate.setDefaultNightMode(PrefManager.darkTheme)
                // recreate() tears this screen down, so queue the message for the new instance
                PendingMessage.text = getString(R.string.backup_restored, count)
                activity?.recreate()
            } catch (e: Exception) {
                requireContext().showToast(getString(R.string.restore_failed, e.message ?: ""))
            }
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        // Rows draw their own divider (see layout/pref_item.xml); remove the list's built-in one
        // so we don't get a second line under each row.
        setDivider(null)
    }

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        preferenceManager?.preferenceDataStore = SettingPreferenceDataStore()
        setPreferencesFromResource(R.xml.preferences, rootKey)

        findPreference<EditTextPreference>(PrefKeys.ACCURACY)?.let {
            it.summary = "${PrefManager.accuracy} m"
            it.setOnPreferenceChangeListener { preference, newValue ->
                // the hooks parse this as a float, so reject anything that isn't a plain number ("1.2.3", ".")
                if ((newValue as String).toFloatOrNull() == null) {
                    requireContext().showToast(getString(R.string.enter_valid_input))
                    false
                } else {
                    preference.summary = "$newValue m"
                    true
                }
            }
        }

        findPreference<ListPreference>(PrefKeys.DARK_THEME)?.setOnPreferenceChangeListener { _, newValue ->
            val newMode = (newValue as String).toInt()
            if (PrefManager.darkTheme != newMode) {
                AppCompatDelegate.setDefaultNightMode(newMode)
                activity?.recreate()
            }
            true
        }

        findPreference<Preference>("backup_export")?.setOnPreferenceClickListener {
            exportLauncher.launch(BackupManager.fileName())
            true
        }
        findPreference<Preference>("backup_restore")?.setOnPreferenceClickListener {
            importLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
            true
        }

        findPreference<Preference>("about")?.setOnPreferenceClickListener {
            requireContext().showAboutDialog()
            true
        }

        findPreference<Preference>(PrefKeys.JOYSTICK)?.let {
            it.setOnPreferenceClickListener {
                if (askOverlayPermission()){
                    if (isJoystickRunning()) {
                        requireContext().stopService(Intent(context,JoystickService::class.java))
                        it.summary = getString(R.string.joystick_disabled)
                    } else if (PrefManager.isStarted) {
                        requireContext().startService(Intent(context,JoystickService::class.java))
                        it.summary = getString(R.string.joystick_enabled)
                    } else {
                        requireContext().showToast(getString(R.string.location_not_select))
                    }
                }
                true
            }
        }
    }

    // Preference dialogs (list / text) are built here with MaterialAlertDialogBuilder so they
    // use the same styling as every other dialog in the app.
    override fun onDisplayPreferenceDialog(preference: Preference) {
        val ctx = requireContext()
        when (preference) {
            is ListPreference -> {
                val entries = preference.entries ?: return
                val values = preference.entryValues ?: return
                MaterialAlertDialogBuilder(ctx)
                    .setTitle(preference.dialogTitle ?: preference.title)
                    .setSingleChoiceItems(entries, preference.findIndexOfValue(preference.value)) { d, which ->
                        val value = values[which].toString()
                        if (preference.callChangeListener(value)) preference.value = value
                        d.dismiss()
                    }
                    .setNegativeButton(R.string.dialog_button_cancel, null)
                    .showStyled()
            }
            is EditTextPreference -> {
                val view = layoutInflater.inflate(R.layout.dialog, null)
                val editText = view.findViewById<EditText>(R.id.search_edittxt)
                if (preference.key == PrefKeys.ACCURACY) {
                    editText.inputType = InputType.TYPE_CLASS_NUMBER
                    editText.keyListener = DigitsKeyListener.getInstance("0123456789.,")
                    editText.addTextChangedListener(getCommaReplacerTextWatcher(editText))
                }
                editText.setText(preference.text)
                editText.setSelection(editText.text.length)
                MaterialAlertDialogBuilder(ctx)
                    .setTitle(preference.dialogTitle ?: preference.title)
                    .setView(view)
                    .setPositiveButton(R.string.dialog_button_save) { _, _ ->
                        val value = editText.text.toString().trim()
                        if (value.isNotEmpty() && preference.callChangeListener(value)) preference.text = value
                    }
                    .setNegativeButton(R.string.dialog_button_cancel, null)
                    .showStyled()
            }
            else -> super.onDisplayPreferenceDialog(preference)
        }
    }

    @Suppress("DEPRECATION") // still reports this app's own services, which is all we need
    private fun isJoystickRunning(): Boolean {
        val manager = requireContext().getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        return manager.getRunningServices(Int.MAX_VALUE)
            .any { it.service.className == JoystickService::class.java.name }
    }


    private fun askOverlayPermission() : Boolean {
        if (Settings.canDrawOverlays(context)){
            return true
        }
        val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context?.applicationContext?.packageName}" ))
        requireContext().startActivity(intent)
        return false
    }


    private fun getCommaReplacerTextWatcher(editText: EditText): TextWatcher {
        return object : TextWatcher {
            override fun beforeTextChanged(
                charSequence: CharSequence,
                i: Int,
                i1: Int,
                i2: Int
            ) {
            }

            override fun onTextChanged(
                charSequence: CharSequence,
                i: Int,
                i1: Int,
                i2: Int
            ) {
            }

            override fun afterTextChanged(editable: Editable) {
                val text = editable.toString()
                if (text.contains(",")) {
                    editText.setText(text.replace(",", "."))
                    editText.setSelection(editText.text.length)
                }
            }
        }
    }
}

class SettingPreferenceDataStore : PreferenceDataStore() {
    override fun getBoolean(key: String?, defValue: Boolean): Boolean {
        return when (key) {
            PrefKeys.HOOKED_SYSTEM -> PrefManager.isSystemHooked
            PrefKeys.RANDOM_POSITION -> PrefManager.isRandomPosition
            PrefKeys.UPDATE_CHECK -> PrefManager.isUpdateCheckEnabled
            PrefKeys.JOYSTICK -> PrefManager.isJoystickEnabled
            else -> throw IllegalArgumentException("Invalid key $key")
        }
    }

    override fun putBoolean(key: String?, value: Boolean) {
        return when (key) {
            PrefKeys.HOOKED_SYSTEM -> PrefManager.isSystemHooked = value
            PrefKeys.RANDOM_POSITION -> PrefManager.isRandomPosition = value
            PrefKeys.UPDATE_CHECK -> PrefManager.isUpdateCheckEnabled = value
            PrefKeys.JOYSTICK -> PrefManager.isJoystickEnabled = value
            else -> throw IllegalArgumentException("Invalid key $key")
        }
    }

    override fun getString(key: String?, defValue: String?): String? {
        return when (key) {
            PrefKeys.ACCURACY -> PrefManager.accuracy
            PrefKeys.DARK_THEME -> PrefManager.darkTheme.toString()
            else -> throw IllegalArgumentException("Invalid key $key")
        }
    }

    override fun putString(key: String?, value: String?) {
        return when (key) {
            PrefKeys.ACCURACY -> PrefManager.accuracy = value
            PrefKeys.DARK_THEME -> PrefManager.darkTheme = value!!.toInt()
            else -> throw IllegalArgumentException("Invalid key $key")
        }
    }
}
