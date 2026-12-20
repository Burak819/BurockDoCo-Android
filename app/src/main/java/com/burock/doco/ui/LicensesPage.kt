package com.burock.doco.ui

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import com.burock.doco.R
import org.json.JSONArray
import org.json.JSONObject

/** One entry of assets/licenses/index.json; [file] holds the text. */
class Component(val name: String, val license: String, val source: String, val file: String)

fun readComponents(json: String): List<Component> = JSONArray(json).let { list ->
    List(list.length()) { i ->
        val item: JSONObject = list.getJSONObject(i)
        Component(item.getString("name"), item.getString("license"), item.getString("source"), item.getString("file"))
    }
}

private fun Context.license(file: String) = assets.open("licenses/$file").use { it.readBytes() }.decodeToString()

@Composable
fun LicensesPage(layout: Layout, back: () -> Unit) {
    val c = LocalDocoColors.current
    val context = LocalContext.current
    val components = remember { readComponents(context.license("index.json")) }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    // In pieces, because some texts are far longer than the screen.
    val text = remember(open) {
        components.find { it.name == open }?.let { context.license(it.file).replace("\r\n", "\n").trim('\n').split(Regex("\n[ \t]*\n")) }.orEmpty()
    }
    ListFrame(Page.LICENSES, layout) {
        item {
            Column(Modifier.padding(bottom = 8.dp), Arrangement.spacedBy(6.dp)) {
                LinkText(stringResource(R.string.back_to_settings), onClick = back)
                PageTitle(stringResource(R.string.lic_title), layout.pick(22, 20, 30))
                DocoText(stringResource(R.string.lic_intro), color = c.muted, size = 12, lineHeight = 19.sp)
            }
        }
        components.forEach { component ->
            item(key = component.name) {
                Column(Modifier.fillMaxWidth().padding(top = 10.dp), Arrangement.spacedBy(2.dp)) {
                    DocoText(component.name, weight = FontWeight.Bold)
                    DocoText(component.license, color = c.muted, size = 11, lineHeight = 16.sp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        val shown = open == component.name
                        LinkText(stringResource(if (shown) R.string.lic_hide else R.string.lic_show), 12) { open = if (shown) null else component.name }
                        LinkText("[${stringResource(R.string.about_source)}]", 12, muted = true) {
                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, component.source.toUri())) }
                                .onFailure { Toast.makeText(context, component.source, Toast.LENGTH_LONG).show() }
                        }
                    }
                }
            }
            if (open == component.name) items(text) { DocoText(it, Modifier.padding(bottom = 10.dp), c.muted, 10, lineHeight = 15.sp) }
            item { Rule() }
        }
    }
}
