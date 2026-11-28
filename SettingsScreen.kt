package com.eazaz.smartnotes.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eazaz.smartnotes.NotesViewModel
import com.eazaz.smartnotes.R
import com.eazaz.smartnotes.calc.CalcEngine
import com.eazaz.smartnotes.data.CalcSettings
import com.eazaz.smartnotes.ui.theme.Ez
import com.eazaz.smartnotes.ui.theme.NoteFont

private val SYMBOLS = listOf('+', '-', '*', '/')

private fun symbolText(op: Char): String = when (op) {
    '-' -> "−"
    '*' -> "×"
    '/' -> "÷"
    else -> "+"
}

private fun nextSymbol(op: Char): Char = SYMBOLS[(SYMBOLS.indexOf(op) + 1) % SYMBOLS.size]

@Composable
fun SettingsScreen(settings: CalcSettings, vm: NotesViewModel, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val ez = Ez.colors
    var newWord by remember { mutableStateOf("") }
    var newOp by remember { mutableStateOf('+') }

    fun addWord() {
        if (newWord.isNotBlank()) {
            vm.setWord(newWord, newOp)
            newWord = ""
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(ez.ground)
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        IconButton(onClick = onBack, modifier = Modifier.padding(top = 8.dp)) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back), tint = ez.ink)
        }
        Text(
            stringResource(R.string.calculation),
            style = MaterialTheme.typography.headlineLarge,
            color = ez.ink,
            modifier = Modifier.padding(horizontal = 8.dp),
        )

        val context = androidx.compose.ui.platform.LocalContext.current
        Card {
            CardTitle(stringResource(R.string.theme))
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth().background(ez.soft, RoundedCornerShape(14.dp)).padding(4.dp),
            ) {
                listOf(
                    com.eazaz.smartnotes.ui.theme.ThemePref.LIGHT to R.string.theme_light,
                    com.eazaz.smartnotes.ui.theme.ThemePref.DARK to R.string.theme_dark,
                    com.eazaz.smartnotes.ui.theme.ThemePref.SYSTEM to R.string.theme_system,
                ).forEach { (m, label) ->
                    val sel = com.eazaz.smartnotes.ui.theme.ThemePref.mode == m
                    Surface(
                        onClick = { com.eazaz.smartnotes.ui.theme.ThemePref.setMode(context, m) },
                        shape = RoundedCornerShape(11.dp),
                        color = if (sel) ez.ink else Color.Transparent,
                        contentColor = if (sel) ez.onInk else ez.ink,
                        modifier = Modifier.weight(1f).height(40.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(stringResource(label), fontSize = 14.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal)
                        }
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.pdf_dark_pages), fontSize = 14.sp, color = ez.ink)
                    Text(stringResource(R.string.pdf_dark_pages_desc), fontSize = 12.5.sp, color = ez.muted)
                }
                androidx.compose.material3.Switch(
                    checked = com.eazaz.smartnotes.ui.theme.ThemePref.darkPages,
                    onCheckedChange = { com.eazaz.smartnotes.ui.theme.ThemePref.setDarkPages(context, it) },
                )
            }
        }

        Card {
            CardTitle(stringResource(R.string.default_mode))
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth().background(ez.soft, RoundedCornerShape(14.dp)).padding(4.dp),
            ) {
                CalcEngine.Mode.values().forEach { m ->
                    val sel = settings.defaultMode == m
                    Surface(
                        onClick = { vm.setDefaultMode(m) },
                        shape = RoundedCornerShape(11.dp),
                        color = if (sel) ez.ink else Color.Transparent,
                        contentColor = if (sel) ez.onInk else ez.ink,
                        modifier = Modifier.weight(1f).height(40.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(modeName(m), fontSize = 14.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal)
                        }
                    }
                }
            }
            Text(
                stringResource(
                    when (settings.defaultMode) {
                        CalcEngine.Mode.AUTO -> R.string.mode_auto_desc
                        CalcEngine.Mode.MANUAL -> R.string.mode_manual_desc
                        CalcEngine.Mode.OFF -> R.string.mode_off_desc
                    },
                ),
                fontSize = 12.5.sp,
                color = ez.muted,
            )
        }

        Card {
            CardTitle(stringResource(R.string.default_symbol))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SYMBOLS.forEach { op ->
                    val sel = settings.defaultOp == op
                    Surface(
                        onClick = { vm.setDefaultOp(op) },
                        shape = RoundedCornerShape(12.dp),
                        color = if (sel) ez.ink else ez.surface,
                        contentColor = if (sel) ez.onInk else ez.ink,
                        border = if (sel) null else BorderStroke(1.dp, ez.line),
                        modifier = Modifier.size(width = 52.dp, height = 44.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(symbolText(op), fontFamily = NoteFont, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }

        Card {
            CardTitle(stringResource(R.string.calc_words))
            Text(stringResource(R.string.calc_words_help), fontSize = 12.5.sp, color = ez.muted)
            settings.words.entries.sortedWith(compareBy<Map.Entry<String, Char>>({ it.value }, { it.key })).forEach { (word, op) ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().height(44.dp)) {
                    SymbolChip(op) { vm.setWord(word, nextSymbol(op)) }
                    Spacer(Modifier.width(12.dp))
                    Text(word, fontSize = 15.sp, color = ez.ink, modifier = Modifier.weight(1f))
                    IconButton(onClick = { vm.removeWord(word) }) {
                        Icon(Icons.Filled.Close, stringResource(R.string.delete), tint = ez.muted, modifier = Modifier.size(18.dp))
                    }
                }
            }
            HorizontalDivider(color = ez.line)
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.height(52.dp)) {
                SymbolChip(newOp, dashed = true) { newOp = nextSymbol(newOp) }
                Spacer(Modifier.width(12.dp))
                Box(Modifier.weight(1f)) {
                    if (newWord.isEmpty()) Text(stringResource(R.string.add_word), color = ez.muted, fontSize = 15.sp)
                    BasicTextField(
                        value = newWord,
                        onValueChange = { newWord = it.replace(" ", "") },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = ez.ink, fontSize = 15.sp),
                        cursorBrush = SolidColor(ez.ink),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { addWord() }),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Surface(onClick = { addWord() }, shape = CircleShape, color = ez.ink, contentColor = ez.onInk, modifier = Modifier.size(36.dp)) {
                    Box(contentAlignment = Alignment.Center) { Icon(Icons.Filled.Add, stringResource(R.string.add), Modifier.size(18.dp)) }
                }
            }
            TextButton(onClick = { vm.resetWords() }) { Text(stringResource(R.string.reset_defaults), color = ez.ink) }
        }

        Text(stringResource(R.string.heading_tip), fontSize = 12.5.sp, color = ez.muted, modifier = Modifier.padding(horizontal = 8.dp))
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun Card(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().background(Ez.colors.surface, RoundedCornerShape(18.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        content = content,
    )
}

@Composable
private fun CardTitle(text: String) {
    Text(text, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = Ez.colors.ink)
}

@Composable
private fun SymbolChip(op: Char, dashed: Boolean = false, onClick: () -> Unit) {
    val ez = Ez.colors
    val fill = when {
        dashed -> Color.Transparent
        op == '+' -> if (ez.dark) Color(0xFF2F3A2C) else Color(0xFFDDE3D3)
        op == '-' -> if (ez.dark) Color(0xFF3D3522) else Color(0xFFF2E6B8)
        else -> ez.soft
    }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = fill,
        contentColor = ez.ink,
        border = if (dashed) BorderStroke(1.5.dp, ez.chipLine) else null,
        modifier = Modifier.size(width = 38.dp, height = 30.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(symbolText(op), fontFamily = NoteFont, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
        }
    }
}
