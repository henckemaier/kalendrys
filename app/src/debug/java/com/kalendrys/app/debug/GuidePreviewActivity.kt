package com.kalendrys.app.debug

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.kalendrys.app.data.settings.ThemeMode
import com.kalendrys.app.domain.guide.GuideCatalog
import com.kalendrys.app.ui.components.GuideContent
import com.kalendrys.app.ui.components.GuideTexts
import com.kalendrys.app.ui.theme.KalendrysTheme
import com.kalendrys.app.ui.theme.Spacing

/**
 * SÓ NO BUILD DE DEPURAÇÃO (v1.13.0, ADR-0005 13.3): mostra o guia ilustrado de um exercício do catálogo,
 * para ver na tela e tirar as capturas do portão, sem tocar em tela, navegação ou banco de produção. Não
 * existe no APK de release.
 *
 * adb shell am start -n com.kalendrys.app/.debug.GuidePreviewActivity --es key supino_reto_halteres
 * adb shell am start -n com.kalendrys.app/.debug.GuidePreviewActivity --es key levantamento_terra_romeno_halteres --es theme dark
 *
 * [EXTRA_THEME]: "light", "dark" ou ausente (segue o aparelho). Chave desconhecida mostra as chaves do catálogo.
 */
class GuidePreviewActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val key = intent.getStringExtra(EXTRA_KEY).orEmpty()
        val theme = when (intent.getStringExtra(EXTRA_THEME)) {
            "light" -> ThemeMode.LIGHT
            "dark" -> ThemeMode.DARK
            else -> ThemeMode.SYSTEM
        }
        setContent {
            KalendrysTheme(themeMode = theme) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    GuidePreview(key)
                }
            }
        }
    }

    companion object {
        const val EXTRA_KEY = "key"
        const val EXTRA_THEME = "theme"
    }
}

@Composable
private fun GuidePreview(key: String) {
    val entry = GuideCatalog.find(key)
    val texts = GuideTexts.of(key)
    Column(
        verticalArrangement = Arrangement.spacedBy(Spacing.l),
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .verticalScroll(rememberScrollState())
            .padding(Spacing.l),
    ) {
        if (entry == null || texts == null) {
            Text("Chave desconhecida: '$key'. Chaves: ${GuideCatalog.entries.joinToString { it.key }}")
            return@Column
        }
        Text(entry.name, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
        GuideContent(entry = entry, texts = texts)
    }
}
