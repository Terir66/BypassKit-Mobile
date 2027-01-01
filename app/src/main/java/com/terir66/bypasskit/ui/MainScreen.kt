package com.terir66.bypasskit.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Article
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.terir66.bypasskit.AppController
import com.terir66.bypasskit.DpiCheckResult
import com.terir66.bypasskit.DpiMethod
import com.terir66.bypasskit.LinkParser
import com.terir66.bypasskit.Screen
import com.terir66.bypasskit.UiState

private val MODE_TITLES = mapOf("dpi" to "Обход DPI", "link" to "Свой сервер", "cf" to "Cloudflare Workers")

@Composable
fun MainScreen(state: UiState) {
    val c = BkTheme.colors
    val scroll = rememberScrollState()
    var showMethods by remember { mutableStateOf(false) }
    var showAdd by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 18.dp, end = 4.dp, top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Подключение", color = c.text, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            IconButton(onClick = { AppController.toggleTheme() }) {
                Icon(if (state.theme == "dark") Icons.Outlined.LightMode else Icons.Outlined.DarkMode, "Сменить тему", tint = c.text2)
            }
            IconButton(onClick = { AppController.setScreen(Screen.Log) }) {
                Icon(Icons.Outlined.Article, "Журнал", tint = c.text2)
            }
            IconButton(onClick = { AppController.setScreen(Screen.Settings) }) {
                Icon(Icons.Outlined.Settings, "Настройки", tint = c.text2)
            }
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = 16.dp),
        ) {
            PowerCard(state)
            Spacer(Modifier.height(12.dp))
            ModeTiles(state)
            Spacer(Modifier.height(12.dp))
            when (state.mode) {
                "dpi" -> DpiPanel(state, onShowAll = { showMethods = true }, onAdd = { showAdd = true })
                "link" -> LinkPanel(state)
                else -> CfPanel(state)
            }
            Spacer(Modifier.height(12.dp))
            Footer(state)
            Spacer(Modifier.height(18.dp))
        }
    }
    if (showMethods) MethodsSheet(state) { showMethods = false }
    if (showAdd) AddMethodDialog { showAdd = false }
}

@Composable
private fun PowerCard(state: UiState) {
    val c = BkTheme.colors
    val busy = state.busy
    val act = state.activeMode
    val pillText: String
    val pillDot: Color
    if (busy) {
        pillText = if (state.busyMode == null) "Отключение…" else "Подключение…"
        pillDot = c.amber
    } else if (act != null) {
        pillText = "Подключено"
        pillDot = c.green
    } else {
        pillText = "Отключено"
        pillDot = c.grayDot
    }
    val btnState = when {
        busy -> PowerButtonState.Busy
        act != null -> PowerButtonState.On
        else -> PowerButtonState.Off
    }
    val title: String
    val detail: String
    when {
        busy && state.busyMode == "dpi" -> {
            title = "Подключение…"
            detail = "Обход DPI · запуск ByeDPI и VPN-ядра" + if (state.connectingText.isNotEmpty()) " · ${state.connectingText}" else ""
        }
        busy && state.busyMode == "link" -> {
            title = "Подключение…"
            detail = "Свой сервер · запуск VPN-ядра" + if (state.connectingText.isNotEmpty()) " · ${state.connectingText}" else ""
        }
        busy && state.busyMode == "cf" -> {
            title = "Подключение…"
            detail = "Cloudflare Workers · запуск VPN-ядра" + if (state.connectingText.isNotEmpty()) " · ${state.connectingText}" else ""
        }
        busy -> {
            title = "Отключение…"
            detail = "Останавливаю VPN-интерфейс"
        }
        act == "dpi" -> {
            title = "Подключено"
            detail = "Обход DPI · ${state.dpiMethods.getOrNull(state.dpiSelected)?.name ?: "—"}"
        }
        act == "link" -> {
            title = "Подключено"
            detail = "Свой сервер · ${AppController.linkTitle()}"
        }
        act == "cf" -> {
            title = "Подключено"
            detail = "Cloudflare Workers · ${state.cfUrl}"
        }
        else -> {
            title = "Отключено"
            detail = if (state.connectError.isNotEmpty()) state.connectError
            else "Нажмите кнопку, чтобы включить VPN для всего телефона"
        }
    }
    val hasError = !busy && act == null && state.connectError.isNotEmpty()
    val ipLine = if (act != null && !busy) "Внешний IP: ${if (state.ipText.isNotEmpty()) state.ipText else "—"}" else "Внешний IP: —"
    BkCard(padding = 16) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            StatusBadge(pillText, pillDot)
            Spacer(Modifier.height(6.dp))
            PowerButton(btnState, progress = 0, onClick = { AppController.onPower() })
            Spacer(Modifier.height(2.dp))
            Text(
                title, fontSize = 23.sp, fontWeight = FontWeight.Bold,
                color = if (busy) c.accentDark else c.text, textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                detail, color = if (hasError) c.red else c.text2, fontSize = 12.5.sp, textAlign = TextAlign.Center,
                lineHeight = 17.sp, maxLines = if (hasError) 4 else 2, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(10.dp))
            Surface(shape = RoundedCornerShape(15.dp), color = c.softBg, border = BorderStroke(1.dp, c.cardBorder)) {
                Row(Modifier.padding(horizontal = 14.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(if (act != null && !busy) c.green else c.grayDot))
                    Spacer(Modifier.width(7.dp))
                    Text(ipLine, color = c.text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun ModeTiles(state: UiState) {
    val c = BkTheme.colors
    val tiles = listOf(
        Triple("link", "Свой сервер", "VLESS · подписка · 4K"),
        Triple("cf", "Cloudflare Workers", "свой Worker · до 40 Мбит/с"),
        Triple("dpi", "Обход DPI", "ByeDPI · YouTube и Discord"),
    )
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (row in tiles.chunked(2)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                for (t in row) {
                    ModeTile(t.first, t.second, t.third, state.mode == t.first, !state.busy, Modifier.weight(1f)) {
                        AppController.selectMode(t.first)
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun ModeTile(key: String, title: String, sub: String, selected: Boolean, enabled: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = BkTheme.colors
    Surface(
        onClick = onClick, enabled = enabled, modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        color = if (selected) c.accentSoft else c.card,
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) c.accent else c.cardBorder),
    ) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            RadioDot(selected, c.accent)
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(title, color = if (enabled) c.text else c.text3, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(sub, color = if (enabled) c.text2 else c.text3, fontSize = 9.8.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

private data class StatusInfo(val text: String, val fg: Color, val bg: Color, val border: Color, val dot: Color)

@Composable
private fun dpiStatus(state: UiState, m: DpiMethod?, res: DpiCheckResult?): StatusInfo {
    val c = BkTheme.colors
    if (state.dpiScanning) {
        if (state.dpiScanSingle) {
            return StatusInfo("Проверка способа «${state.dpiCheckName}»…", c.accentDark, c.accentSoft, c.accentLight, c.accent)
        }
        val best = state.dpiBest?.let { " · лучший результат $it/13" } ?: ""
        return StatusInfo("Идёт подбор способов: проверено ${state.dpiDone} из ${state.dpiTotal}$best", c.accentDark, c.accentSoft, c.accentLight, c.accent)
    }
    if (m == null) return StatusInfo("Нет доступных способов — нажмите «Обновить»", c.text2, c.softBg, c.cardBorder, c.grayDot)
    if (res == null) return StatusInfo("Не проверен — нажмите «Проверить» или «Подобрать»", c.text2, c.softBg, c.cardBorder, c.grayDot)
    if (!res.ok) return StatusInfo("Ошибка проверки: ${res.err.ifEmpty { "не удалось запустить ciadpi" }}".take(70), c.red, c.errBg, c.errBorder, c.red)
    return when {
        // 12 из 13 — уже рабочий способ: YouTube 6/6 + Discord 6/7 либо YouTube 5/6 + Discord 7/7
        res.total >= 12 -> StatusInfo("Работает · сайты ${res.total} из 13 · YouTube ${res.yt}/6 · Discord ${res.dc}/7", c.green, c.okBg, c.okBorder, c.green)
        res.total > 0 -> StatusInfo("Работает частично · сайты ${res.total} из 13 · YouTube ${res.yt}/6 · Discord ${res.dc}/7", c.amberText, c.warnBg, c.warnBorder, c.amber)
        else -> StatusInfo("Не работает · сайты 0 из 13 · YouTube 0/6 · Discord 0/7", c.red, c.errBg, c.errBorder, c.red)
    }
}

@Composable
private fun DpiPanel(state: UiState, onShowAll: () -> Unit, onAdd: () -> Unit) {
    val c = BkTheme.colors
    val m = state.dpiMethods.getOrNull(state.dpiSelected)
    val res = m?.let { state.dpiResults[it.args] }
    val scanning = state.dpiScanning
    val idle = !state.busy && !scanning && !state.linkProbing && state.activeMode == null
    val locked = state.busy || state.linkProbing
    val st = dpiStatus(state, m, res)
    BkCard(padding = 14) {
        Column(Modifier.fillMaxWidth()) {
            Surface(shape = RoundedCornerShape(14.dp), color = st.bg, border = BorderStroke(1.dp, st.border), modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(9.dp).clip(CircleShape).background(st.dot))
                    Spacer(Modifier.width(8.dp))
                    Text(st.text, color = st.fg, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, lineHeight = 16.sp)
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp)).background(c.softBg).border(1.dp, c.cardBorder, RoundedCornerShape(14.dp)),
            ) {
                IconButton(onClick = { AppController.cycleDpi(-1) }, enabled = idle && state.dpiMethods.isNotEmpty()) {
                    Icon(Icons.Filled.ChevronLeft, "Предыдущий способ", tint = if (idle) c.accent else c.grayDot)
                }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    val selText = when {
                        scanning -> if (state.dpiScanSingle) "Проверка · ${state.dpiCheckName}" else "Подбор: ${state.dpiDone} из ${state.dpiTotal}"
                        m != null -> "${state.dpiSelected + 1} из ${state.dpiMethods.size} · ${m.name}"
                        else -> "Способы не загружены"
                    }
                    Text(selText, color = if (scanning) c.accentDark else c.text, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (!scanning && m != null) {
                        Text(catTitle(m.cat), color = c.text2, fontSize = 10.5.sp, maxLines = 1)
                    }
                }
                IconButton(onClick = { AppController.cycleDpi(1) }, enabled = idle && state.dpiMethods.isNotEmpty()) {
                    Icon(Icons.Filled.ChevronRight, "Следующий способ", tint = if (idle) c.accent else c.grayDot)
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BkPillButton("Проверить", { AppController.checkSelectedDpi() }, Modifier.weight(1f), enabled = idle && m != null)
                if (scanning) {
                    BkPillButton("Остановить", { AppController.cancelDpiScan() }, Modifier.weight(1f), primary = true, enabled = !state.busy)
                } else {
                    BkPillButton("Подобрать", { AppController.startDpiScan() }, Modifier.weight(1f), primary = true, enabled = idle && state.dpiMethods.isNotEmpty())
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BkPillButton(
                    if (state.dpiRemoteLoading) "Загрузка…" else "Обновить",
                    { AppController.refreshDpiMethods() }, Modifier.weight(1f),
                    enabled = !locked && !scanning && !state.dpiRemoteLoading,
                )
                if (m != null && m.cat == "user") {
                    BkPillButton("Удалить", { AppController.deleteCurrentDpiMethod() }, Modifier.weight(1f), enabled = idle)
                } else {
                    BkPillButton("Добавить", onAdd, Modifier.weight(1f), enabled = !locked && !scanning)
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BkPillButton("Все способы (${state.dpiMethods.size})", onShowAll, Modifier.weight(1f), enabled = !locked && !scanning)
                BkPillButton("Копировать команду", { m?.let { AppController.copyText("Команда способа", it.args) } }, Modifier.weight(1f), enabled = m != null)
            }
            if (m != null) {
                Spacer(Modifier.height(8.dp))
                Text(m.args, color = c.text3, fontSize = 10.sp, fontFamily = FontFamily.Monospace, lineHeight = 13.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

private fun catTitle(cat: String): String = when (cat) {
    "builtin" -> "Встроенный способ (NetFix Mobile · ByeDPI Manager · ByeByeDPI)"
    "remote" -> "Получен с GitHub"
    else -> "Свой способ"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MethodsSheet(state: UiState, onDismiss: () -> Unit) {
    val c = BkTheme.colors
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = c.card) {
        Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth()) {
            Text("Способы обхода DPI", color = c.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text(
                "Проверено способов: ${state.dpiResults.count { it.value.ok }}, из них рабочих (≥ 12/13): ${state.dpiResults.values.count { it.ok && it.total >= 12 }}. Нажмите на способ, чтобы выбрать.",
                color = c.text2, fontSize = 11.5.sp, modifier = Modifier.padding(top = 2.dp, bottom = 8.dp),
            )
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 500.dp)) {
                itemsIndexed(state.dpiMethods) { i, m ->
                    val r = state.dpiResults[m.args]
                    val sel = i == state.dpiSelected
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .background(if (sel) c.accentSoft else Color.Transparent)
                            .clickable(enabled = !state.busy && !state.dpiScanning) {
                                AppController.selectDpiAt(i)
                                onDismiss()
                            }
                            .padding(horizontal = 8.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioDot(sel, if (sel) c.accent else c.grayDot)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(m.name, color = c.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(catTitle(m.cat), color = c.text2, fontSize = 10.sp, maxLines = 1)
                        }
                        val txt: String
                        val col: Color
                        when {
                            r == null -> { txt = "не проверен"; col = c.text3 }
                            !r.ok -> { txt = "ошибка"; col = c.red }
                            r.total >= 12 -> { txt = "${r.total}/13 · ${"%.1f".format(r.ms / 1000.0)} с"; col = c.green }
                            r.total > 0 -> { txt = "${r.total}/13"; col = c.amberText }
                            else -> { txt = "0/13"; col = c.red }
                        }
                        Text(txt, color = col, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
        }
    }
}

@Composable
private fun AddMethodDialog(onDismiss: () -> Unit) {
    val c = BkTheme.colors
    val clipboard = LocalClipboardManager.current
    var text by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.card,
        title = { Text("Добавить способ обхода DPI", color = c.text, fontSize = 17.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column {
                Text(
                    "Вставьте строку аргументов ByeDPI (например: -d1 -s1+s -f-1 -Qr -a1) или текст «Поделиться» из NetFix — название подхватится. После добавления способ сразу проверится.",
                    color = c.text2, fontSize = 12.sp, lineHeight = 16.sp,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = text, onValueChange = { text = it; error = "" }, modifier = Modifier.fillMaxWidth(),
                    minLines = 3, maxLines = 5, textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = c.text),
                    placeholder = { Text("Способ NetFix «Название»\n-аргументы…", fontSize = 12.sp, color = c.text3) },
                    shape = RoundedCornerShape(12.dp),
                    colors = fieldColors(),
                )
                if (error.isNotEmpty()) {
                    Text(error, color = c.red, fontSize = 11.5.sp, modifier = Modifier.padding(top = 4.dp))
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BkPillButton("Вставить из буфера", {
                        val clip = clipboard.getText()?.text
                        if (!clip.isNullOrEmpty()) { text = clip; error = "" }
                    }, Modifier.weight(1f), height = 38)
                    BkPillButton("Очистить", { text = ""; error = "" }, Modifier.weight(1f), height = 38)
                }
            }
        },
        confirmButton = {
            BkPillButton("Проверить и добавить", {
                if (AppController.addDpiMethod(text)) onDismiss()
                else error = "Не удалось распознать команду: нужны аргументы, начинающиеся с «-»"
            }, primary = true)
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена", color = c.text2) } },
    )
}

@Composable
fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = BkTheme.colors.accent,
    unfocusedBorderColor = BkTheme.colors.cardBorder,
    disabledBorderColor = BkTheme.colors.cardBorder,
    focusedContainerColor = BkTheme.colors.inputBg,
    unfocusedContainerColor = BkTheme.colors.inputBg,
    disabledContainerColor = BkTheme.colors.btnDisabledBg,
    cursorColor = BkTheme.colors.accent,
    focusedTextColor = BkTheme.colors.text,
    unfocusedTextColor = BkTheme.colors.text,
)

@Composable
private fun LinkPanel(state: UiState) {
    val c = BkTheme.colors
    val idle = !state.busy && !state.linkProbing && !state.dpiScanning && state.activeMode == null
    val total = state.linkItems.size
    BkCard(padding = 14) {
        Column(Modifier.fillMaxWidth()) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BkPillButton(
                    if (state.linkSource == "public") "Публичные списки" else "Своя ссылка",
                    { AppController.toggleLinkSource() }, Modifier.weight(1f),
                    enabled = !state.busy && !state.linkLoading && !state.linkProbing,
                )
                BkPillButton(
                    "Обновить", { AppController.refreshLinks() }, Modifier.weight(1f),
                    enabled = !state.busy && !state.linkLoading && !state.linkProbing && (state.linkSource == "public" || LinkParser.looksLikeUrl(state.linkUri)),
                )
            }
            Spacer(Modifier.height(8.dp))
            if (state.linkSource == "manual") {
                OutlinedTextField(
                    value = state.linkUri, onValueChange = { AppController.setLinkUri(it) }, modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("vless://… · vmess://… · ss://… · https://…/sub", fontSize = 11.5.sp, color = c.text3) },
                    textStyle = TextStyle(fontSize = 12.sp, color = c.text, fontFamily = FontFamily.Monospace),
                    minLines = 2, maxLines = 4, shape = RoundedCornerShape(12.dp), colors = fieldColors(),
                )
                Spacer(Modifier.height(6.dp))
                BkPillButton(
                    "Загрузить", { AppController.applyLinkInput() }, Modifier.fillMaxWidth(), height = 38,
                    enabled = !state.busy && !state.linkLoading && !state.linkProbing,
                )
            } else {
                Surface(shape = RoundedCornerShape(12.dp), color = c.inputBg, border = BorderStroke(1.dp, c.cardBorder), modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "Публичные списки (РФ) · GitHub · 13 источников · обновляются каждый час",
                        fontSize = 11.5.sp, color = c.text2, modifier = Modifier.padding(12.dp),
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp)).background(c.softBg).border(1.dp, c.cardBorder, RoundedCornerShape(14.dp)),
            ) {
                IconButton(onClick = { AppController.cycleLink(-1) }, enabled = total > 0 && !state.busy && !state.linkProbing) {
                    Icon(Icons.Filled.ChevronLeft, "Предыдущий сервер", tint = if (total > 0 && !state.busy) c.accent else c.grayDot)
                }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    when {
                        state.linkProbing -> {
                            Text("Подбор: проверено ${state.linkProbeDone} · рабочих ${state.linkProbeOk}", color = c.accentDark, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, textAlign = TextAlign.Center)
                        }
                        state.linkLoading -> Text("Загрузка списка серверов…", color = c.text2, fontSize = 12.5.sp)
                        total == 0 && state.linkError.isNotEmpty() -> Text(state.linkError, color = c.red, fontSize = 11.5.sp, maxLines = 2, textAlign = TextAlign.Center)
                        total == 0 -> Text(
                            if (state.linkSource == "public") "Нажмите «Обновить», чтобы загрузить серверы" else "Вставьте ссылку или адрес подписки",
                            color = c.text2, fontSize = 11.5.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(vertical = 6.dp),
                        )
                        else -> {
                            Text("${state.linkSelected + 1} из $total · ${AppController.linkTitle()}", color = c.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(AppController.linkDetailText(), color = c.text2, fontSize = 10.5.sp, maxLines = 1, modifier = Modifier.padding(bottom = 4.dp))
                        }
                    }
                }
                IconButton(onClick = { AppController.cycleLink(1) }, enabled = total > 0 && !state.busy && !state.linkProbing) {
                    Icon(Icons.Filled.ChevronRight, "Следующий сервер", tint = if (total > 0 && !state.busy) c.accent else c.grayDot)
                }
            }
            if (state.linkProbing) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { (state.linkProbeDone.toFloat() / AppController.LINK_PROBE_MAX_CHECK).coerceIn(0f, 1f) },
                    color = c.accent, trackColor = c.accentLight, modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                )
                Spacer(Modifier.height(4.dp))
                Text("лучший: ${"%.1f".format(state.linkProbeBestKbps / 1000.0)} Мбит/с", color = c.text2, fontSize = 11.sp)
            }
            Spacer(Modifier.height(8.dp))
            if (state.linkProbing) {
                BkPillButton("Остановить", { AppController.cancelLinkProbe() }, Modifier.fillMaxWidth(), primary = true, enabled = !state.busy)
            } else {
                BkPillButton("Подобрать", { AppController.startLinkProbe() }, Modifier.fillMaxWidth(), primary = true, enabled = idle && total > 0)
            }
        }
    }
}

@Composable
private fun CfPanel(state: UiState) {
    val c = BkTheme.colors
    val locked = state.busy
    BkCard(padding = 14) {
        Column(Modifier.fillMaxWidth()) {
            Text("Адрес Worker", color = c.text2, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            OutlinedTextField(
                value = state.cfUrl, onValueChange = { AppController.setCfUrl(it) }, enabled = !locked,
                modifier = Modifier.fillMaxWidth(), singleLine = true,
                placeholder = { Text("https://имя.аккаунт.workers.dev", fontSize = 12.sp, color = c.text3) },
                textStyle = TextStyle(fontSize = 13.sp, color = c.text), shape = RoundedCornerShape(12.dp), colors = fieldColors(),
            )
            Spacer(Modifier.height(8.dp))
            Text("UUID", color = c.text2, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            OutlinedTextField(
                value = state.cfUuid, onValueChange = { AppController.setCfUuid(it) }, enabled = !locked,
                modifier = Modifier.fillMaxWidth(), singleLine = true,
                textStyle = TextStyle(fontSize = 12.sp, color = c.text, fontFamily = FontFamily.Monospace), shape = RoundedCornerShape(12.dp), colors = fieldColors(),
            )
            Spacer(Modifier.height(8.dp))
            Text("Путь WebSocket", color = c.text2, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            OutlinedTextField(
                value = state.cfPath, onValueChange = { AppController.setCfPath(it) }, enabled = !locked,
                modifier = Modifier.fillMaxWidth(), singleLine = true,
                textStyle = TextStyle(fontSize = 12.sp, color = c.text, fontFamily = FontFamily.Monospace), shape = RoundedCornerShape(12.dp), colors = fieldColors(),
            )
            Spacer(Modifier.height(10.dp))
            BkPillButton("Скопировать код Worker", { AppController.copyWorkerCode() }, Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            Text(
                "Код Worker уже содержит ваш UUID и путь WS. Разверните его в Cloudflare (Workers & Pages → Create Worker → вставить код → Deploy) и вставьте адрес вида https://….workers.dev",
                color = c.text2, fontSize = 11.sp, lineHeight = 15.sp,
            )
        }
    }
}

@Composable
private fun Footer(state: UiState) {
    val c = BkTheme.colors
    Column(Modifier.fillMaxWidth()) {
        BkPillButton(
            if (state.checking) "Проверка…" else "Проверить подключение", { AppController.checkConnection() },
            Modifier.fillMaxWidth(), enabled = state.activeMode != null && !state.busy && !state.checking, height = 44,
        )
        if (state.checkText.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            val col = if (state.checkText == "Доступно ${AppController.CHECK_HOSTS.size} из ${AppController.CHECK_HOSTS.size}") c.green else c.amber
            Text(state.checkText, color = col, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
        }
        Spacer(Modifier.height(10.dp))
        Text("Bypass Kit ${state.version} · VPN-интерфейс Android", color = c.text3, fontSize = 11.sp, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
    }
}
