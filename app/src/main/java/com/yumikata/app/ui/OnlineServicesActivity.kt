package com.yumikata.app.ui

import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.materialswitch.MaterialSwitch
import com.yumikata.app.Prefs
import com.yumikata.app.R
import com.yumikata.app.translation.GroupTranslator
import com.yumikata.app.translation.llm.PromptKind

/** Servicios en línea opcionales y las instrucciones de los modelos de lenguaje. */
class OnlineServicesActivity : SettingsSubPageActivity() {

    override val layoutResId = R.layout.activity_online_services

    private lateinit var services: OnlineServicesController

    override fun onContentCreated(savedInstanceState: Bundle?) {
        val prefs = Prefs(this)
        header(R.id.headerOnlineTranslations, R.string.settings_header_online_translations)
        header(R.id.headerAdvancedLlm, R.string.settings_header_advanced_llm)

        val context = findViewById<View>(R.id.rowLlmContext)
        text(context, R.string.settings_llm_context_title, R.string.settings_llm_context_subtitle)
        context.findViewById<MaterialSwitch>(R.id.switchRowToggle).apply {
            isChecked = prefs.llmContextEnabled
            setOnCheckedChangeListener { _, on -> prefs.llmContextEnabled = on }
            context.setOnClickListener { toggle() }
        }
        prompt(R.id.rowPromptSystem, R.string.llm_prompt_row_system_title, R.string.llm_prompt_row_system_subtitle, PromptKind.SYSTEM)
        prompt(R.id.rowPromptTranslation, R.string.llm_prompt_row_translation_title, R.string.llm_prompt_row_translation_subtitle, PromptKind.TRANSLATION)
        prompt(R.id.rowPromptBatch, R.string.llm_prompt_row_batch_title, R.string.llm_prompt_row_batch_subtitle, PromptKind.BATCH)

        services = OnlineServicesController(this, findViewById(android.R.id.content), lifecycleScope)
        findViewById<MaterialToolbar>(R.id.toolbar).apply {
            inflateMenu(R.menu.menu_translation_services)
            setOnMenuItemClickListener { item ->
                item.title = getString(if (services.toggleEditMode()) R.string.label_done else R.string.label_edit)
                true
            }
        }
    }

    override fun onResume() {
        super.onResume()
        services.rebind()
        GroupTranslator.reconcileShared(this)
    }

    private fun header(id: Int, title: Int) {
        findViewById<View>(id).findViewById<TextView>(R.id.tvGroupTitle).text = getString(title)
    }

    private fun text(row: View, title: Int, subtitle: Int) {
        row.findViewById<TextView>(R.id.tvRowTitle).text = getString(title)
        row.findViewById<TextView>(R.id.tvRowSubtitle).apply {
            text = getString(subtitle)
            isVisible = true
        }
    }

    private fun prompt(id: Int, title: Int, subtitle: Int, kind: PromptKind) {
        val row = findViewById<View>(id)
        text(row, title, subtitle)
        row.setOnClickListener { startActivity(LlmPromptEditorActivity.intent(this, kind)) }
    }
}
