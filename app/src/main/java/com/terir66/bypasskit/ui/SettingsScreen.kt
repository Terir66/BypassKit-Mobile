package com.terir66.bypasskit.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.terir66.bypasskit.AppController
import com.terir66.bypasskit.Screen
import com.terir66.bypasskit.UiState

private val THEME_OPTIONS = listOf("light" to "Светлая", "dark" to "Тёмная")
private val DOH_OPTIONS = listOf(
    "cloudflare" to "Cloudflare 1.1.1.1", "google" to "Google 8.8.8.8", "quad9" to "Quad9 9.9.9.9", "adguard" to "AdGuard",
)
private val MTU_OPTIONS = listOf("1500" to "1500", "1400" to "1400", "1280" to "1280")
private val STACK_OPTIONS = listOf("gvisor" to "gvisor (рекомендуется)", "mixed" to "mixed")

@Composable
fun SettingsScreen(state: UiState) {
    val c = BkTheme.colors
    val scroll = rememberScrollState()
    Column(Modifier.fillMaxSize()) {
        BackHeader("Настройки", { AppController.setScreen(Screen.Main) })
        Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = 16.dp)) {
            BkSectionLabel("ОФОРМЛЕНИЕ")
            BkCard(padding = 14) {
                Column(Modifier.fillMaxWidth()) {
                    Text("Тема оформления", color = c.text, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                    Text("Светлая или тёмная — применяется сразу и сохраняется", color = c.text2, fontSize = 11.5.sp, lineHeight = 15.sp)
                    Spacer(Modifier.height(8.dp))
                    BkSelectorRow(THEME_OPTIONS, state.theme, { AppController.setTheme(it) })
                }
            }
            BkSectionLabel("ПОДКЛЮЧЕНИЕ")
            BkCard(padding = 14) {
                Column(Modifier.fillMaxWidth()) {
                    BkSwitchRow(
                        "Автоподбор при запуске",
                        "«Обход DPI»: проверить способ и подобрать рабочий; «Свой сервер» → «Публичные»: выбрать лучший сервер",
                        state.autoProbe,
                    ) { AppController.toggleAutoProbe() }
                    BkDivider()
                    BkSwitchRow(
                        "Проверять связь после включения",
                        "«Обход DPI»: проверить, что YouTube открывается; VPN-режимы: проверить внешний IP; иначе подключение отменяется",
                        state.verifyAfter,
                    ) { AppController.toggleVerify() }
                    BkDivider()
                    Text("DNS через VPN (DoH)", color = c.text, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                    Text("Для режимов «Свой сервер» и «Cloudflare Workers»", color = c.text2, fontSize = 11.5.sp, lineHeight = 15.sp)
                    Spacer(Modifier.height(8.dp))
                    BkSelectorRow(DOH_OPTIONS, state.doh, { AppController.setDoh(it) })
                    BkDivider()
                    Text("MTU VPN-интерфейса", color = c.text, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                    Text("Меньше — если соединение рвётся на больших пакетах", color = c.text2, fontSize = 11.5.sp)
                    Spacer(Modifier.height(8.dp))
                    BkSelectorRow(MTU_OPTIONS, state.mtu.toString(), { AppController.setMtu(it.toInt()) })
                    BkDivider()
                    Text("Стек TUN", color = c.text, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(8.dp))
                    BkSelectorRow(STACK_OPTIONS, state.stack, { AppController.setStack(it) })
                    BkDivider()
                    BkSwitchRow("Strict route", "Запрещает трафик мимо VPN, если туннель недоступен", state.strictRoute) {
                        AppController.toggleStrict()
                    }
                }
            }
            BkSectionLabel("ДОПОЛНИТЕЛЬНО")
            BkCard(padding = 14) {
                Column(Modifier.fillMaxWidth()) {
                    Text("Напрямую мимо VPN", color = c.text, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Домены и IP/CIDR через запятую или с новой строки — идут напрямую, минуя VPN (банки, госуслуги, локальные сервисы)",
                        color = c.text2, fontSize = 11.5.sp, lineHeight = 15.sp,
                    )
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = state.directBypass, onValueChange = { AppController.setDirectBypass(it) },
                        modifier = Modifier.fillMaxWidth(), minLines = 2, maxLines = 4,
                        placeholder = { Text("gosuslugi.ru, sberbank.ru\n10.0.0.0/8", fontSize = 11.5.sp, color = c.text3) },
                        textStyle = TextStyle(fontSize = 12.sp, color = c.text, fontFamily = FontFamily.Monospace),
                        shape = RoundedCornerShape(12.dp), colors = fieldColors(),
                    )
                    BkDivider()
                    BkSwitchRow("Подробный журнал", "Уровень info для sing-box: больше деталей в «Журнале»", state.verboseLog) {
                        AppController.toggleVerbose()
                    }
                }
            }
            BkSectionLabel("О ПРОГРАММЕ")
            BkCard(padding = 16) {
                Column(Modifier.fillMaxWidth()) {
                    Text("Bypass Kit ${state.version}", color = c.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(3.dp))
                    Text(
                        "sing-box 1.14.12 · ByeDPI 0.17.3 · VLESS, Hysteria2, Reality, Shadowsocks и др.",
                        color = c.text2, fontSize = 11.5.sp, lineHeight = 15.sp,
                    )
                    Text("Android 8+ · VPN-интерфейс средствами Android VpnService", color = c.text2, fontSize = 11.5.sp, lineHeight = 15.sp)
                }
            }
            Spacer(Modifier.height(18.dp))
        }
    }
}
