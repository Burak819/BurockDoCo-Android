package com.burock.doco

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.webkit.CookieManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

class MainActivity : ComponentActivity() {
    private val link = mutableStateOf("")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handle(intent)
        setContent { MaterialTheme { Surface(Modifier.fillMaxSize()) { Screen(link.value) { link.value = it } } } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent) {
        if (intent.action == Intent.ACTION_SEND) {
            val found = firstLink(intent.getStringExtra(Intent.EXTRA_TEXT))
            AppLog.add(if (found == null) "Paylaş: metinde link yok" else "Paylaş: link geldi ($found)")
            found?.let { link.value = it }
        }
        // adb can start a trial directly: am start … --es job COMPARE --es link https://…
        if (BuildConfig.DEBUG) intent.getStringExtra("job")?.let { name ->
            intent.getStringExtra("link")?.let { link.value = it }
            JobService.start(this, Job.valueOf(name), firstLink(link.value))
        }
    }
}

@Composable
private fun Screen(link: String, onLink: (String) -> Unit) {
    val context = LocalContext.current
    val lines by AppLog.lines.collectAsState()
    val list = rememberLazyListState()
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        AppLog.add(if (it) "Bildirim izni verildi" else "Bildirim izni verilmedi")
    }
    LaunchedEffect(lines) { if (lines.isNotEmpty()) list.scrollToItem(lines.lastIndex) }

    Column(Modifier.safeDrawingPadding().padding(12.dp), Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(link, onLink, Modifier.fillMaxWidth(), label = { Text("Link") }, singleLine = true)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Job.entries.forEach { job ->
                Button({ JobService.start(context, job, firstLink(link)) }) { Text(job.title, fontSize = 12.sp) }
            }
            Small("Instagram girişi") { context.startActivity(Intent(context, InstagramLoginActivity::class.java)) }
            Small("Çerezleri sil") {
                CookieVault(context).clear()
                CookieManager.getInstance().removeAllCookies(null)
                AppLog.add("Çerezler silindi")
            }
            Small("Bildirim izni") {
                if (Build.VERSION.SDK_INT >= 33) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                else AppLog.add("Bu Android sürümünde bildirim izni gerekmiyor")
            }
            Small("Pil izni") { PowerSettings.askBatteryExemption(context) }
            Small("Otomatik başlatma") { PowerSettings.openAutoStart(context) }
            Small("Logu temizle") { AppLog.clear() }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), list) {
            items(lines) { Text(it, fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 14.sp) }
        }
    }
}

@Composable
private fun Small(text: String, onClick: () -> Unit) = OutlinedButton(onClick) { Text(text, fontSize = 12.sp) }
