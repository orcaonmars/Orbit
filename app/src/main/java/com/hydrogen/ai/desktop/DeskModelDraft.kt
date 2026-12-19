package com.hydrogen.ai.desktop

import androidx.compose.ui.platform.LocalResources
import com.hydrogen.ai.R

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.hydrogen.ai.model.LocalServerPresets
import com.hydrogen.ai.model.ProviderPreset
import com.hydrogen.ai.ui.components.OrbitButton
import com.hydrogen.ai.ui.components.OrbitButtonStyle
import com.hydrogen.ai.ui.theme.OrbitCodeStyle

/** A suggested address, not a discovered server or a transfer of trust from the desktop socket. */
internal class DeskModelDraft private constructor(
    val host: String, val preset: ProviderPreset, val baseUrl: String
) {
    companion object {
        fun choices(host: String?): List<DeskModelDraft> {
            val address = host?.let(DeskAddress::parse)?.takeUnless { it.tailnet } ?: return emptyList()
            val urls = LocalServerPresets.wifiPresets(address.host)
            return listOf(ProviderPreset.LM_STUDIO, ProviderPreset.OLLAMA).mapNotNull { preset ->
                val port = preset.defaultBaseUrl.substringAfterLast(':')
                val url = urls.firstOrNull { it.baseUrl.endsWith(":$port") } ?: return@mapNotNull null
                DeskModelDraft(address.host, preset, url.baseUrl)
            }
        }
    }
}

@Composable
internal fun DeskModelServers(host: String?, onChoose: (DeskModelDraft) -> Unit) {
    val uiResources = LocalResources.current
    var expanded by remember(host) { mutableStateOf(false) }
    DeskCard {
        OrbitButton(if (expanded) "Hide server addresses" else "Local model server",
            { expanded = !expanded }, Modifier.fillMaxWidth().semantics {
                stateDescription = if (expanded) uiResources.getString(R.string.ui_expanded) else uiResources.getString(R.string.ui_collapsed)
            }, style = OrbitButtonStyle.Secondary)
        if (expanded) {
            val choices = remember(host) { DeskModelDraft.choices(host) }
            if (choices.isEmpty()) {
                DeskHint("Connect over your home Wi-Fi to use this PC’s address. You can also enter a server in Models.")
            } else {
                DeskHint("Check the address on your PC. These are common ports, not verified servers. Wi-Fi chats are unencrypted. No key is sent.")
                choices.forEach { draft ->
                    Text(draft.baseUrl, Modifier.fillMaxWidth(), style = OrbitCodeStyle)
                    OrbitButton("Set up ${draft.preset.title}", { onChoose(draft) }, Modifier.fillMaxWidth(),
                        style = OrbitButtonStyle.Tonal)
                }
                DeskHint("Choosing a server opens a draft. Nothing is saved or contacted yet.")
            }
        }
    }
}
