package io.github.syedtahseen.geohook.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.text.method.DigitsKeyListener
import android.view.View
import android.widget.EditText
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.preference.EditTextPreference
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceDataStore
import androidx.preference.PreferenceFragmentCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.github.syedtahseen.geohook.R
import io.github.syedtahseen.geohook.ui.viewmodel.MainViewModel
import io.github.syedtahseen.geohook.utils.BackupManager
import io.github.syedtahseen.geohook.utils.JoystickService
import io.github.syedtahseen.geohook.utils.PrefKeys
import io.github.syedtahseen.geohook.utils.PrefManager
import io.github.syedtahseen.geohook.utils.ext.PendingMessage
import io.github.syedtahseen.geohook.utils.ext.showAboutDialog
import io.github.syedtahseen.geohook.utils.ext.showStyled
import io.github.syedtahseen.geohook.utils.ext.showToast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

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
            }.onFailure { Timber.e(it, "Backup export failed") }.isSuccess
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
                PendingMessage.text = getString(R.string.backup_restored, count)
                activity?.recreate()
            } catch (e: Exception) {
                Timber.e(e, "Backup restore failed")
                requireContext().showToast(getString(R.string.restore_failed, e.message ?: ""))
            }
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setDivider(null)
    }

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        preferenceManager?.preferenceDataStore = SettingPreferenceDataStore()
        setPreferencesFromResource(R.xml.preferences, rootKey)

        findPreference<EditTextPreference>(PrefKeys.ACCURACY)?.let {
            it.summary = "${PrefManager.accuracy} m"
            it.setOnPreferenceChangeListener { preference, newValue ->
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

        findPreference<Preference>(PrefKeys.BACKUP_EXPORT)?.setOnPreferenceClickListener {
            exportLauncher.launch(BackupManager.fileName())
            true
        }
        findPreference<Preference>(PrefKeys.BACKUP_RESTORE)?.setOnPreferenceClickListener {
            importLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
            true
        }

        findPreference<Preference>(PrefKeys.ABOUT)?.setOnPreferenceClickListener {
            requireContext().showAboutDialog()
            true
        }

        findPreference<Preference>(PrefKeys.JOYSTICK)?.let {
            it.setOnPreferenceClickListener {
                if (askOverlayPermission()) {
                    val service = Intent(requireContext(), JoystickService::class.java)
                    if (JoystickService.running) {
                        requireContext().stopService(service)
                        it.summary = getString(R.string.joystick_disabled)
                    } else if (PrefManager.isStarted) {
                        requireContext().startService(service)
                        it.summary = getString(R.string.joystick_enabled)
                    } else {
                        requireContext().showToast(getString(R.string.location_not_select))
                    }
                }
                true
            }
        }
    }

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
                    editText.doAfterTextChanged { text ->
                        if (text?.contains(",") == true) {
                            editText.setText(text.toString().replace(",", "."))
                            editText.setSelection(editText.text.length)
                        }
                    }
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

    private fun askOverlayPermission(): Boolean {
        val context = requireContext()
        if (Settings.canDrawOverlays(context)) return true
        context.startActivity(
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
        )
        return false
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
