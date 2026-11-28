package com.eazaz.smartnotes.ui

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eazaz.smartnotes.R
import com.eazaz.smartnotes.ui.theme.DarkEz
import com.eazaz.smartnotes.ui.theme.Ez
import com.eazaz.smartnotes.ui.theme.NoteFont

/** "How to use": every feature with a real example. */
@Composable
fun HelpScreen(onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val ez = Ez.colors
    val bold = SpanStyle(fontWeight = FontWeight.Bold)
    fun ref(i: Int) = SpanStyle(color = ez.ref(i), fontWeight = FontWeight.SemiBold)

    Column(
        Modifier
            .fillMaxSize()
            .background(ez.ground)
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        IconButton(onClick = onBack, modifier = Modifier.padding(top = 8.dp)) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back), tint = ez.ink)
        }
        Column(Modifier.padding(horizontal = 8.dp)) {
            Text(stringResource(R.string.how_to_use), style = MaterialTheme.typography.headlineLarge, color = ez.ink)
            Text(stringResource(R.string.help_intro), fontSize = 14.sp, color = ez.muted, modifier = Modifier.padding(top = 6.dp))
        }

        HelpCard(1, stringResource(R.string.help1_title), stringResource(R.string.help1_body)) {
            Example(AnnotatedString("rice 50 * 2 = 100\negg 10 + beef 10 = 20\n200 + 10% = 220\n১০ + ৫ = ১৫"))
        }
        HelpCard(2, stringResource(R.string.help2_title), stringResource(R.string.help2_body)) {
            Example(buildAnnotatedString {
                append("Egg "); withStyle(ref(0)) { append("120") }; append("\nBeef "); withStyle(ref(1)) { append("750") }
                append("\ntotal = "); withStyle(ref(0)) { append("120") }; append(" + "); withStyle(ref(1)) { append("750") }
                append(" = "); withStyle(bold) { append("870") }
            })
        }
        HelpCard(3, stringResource(R.string.help3_title), stringResource(R.string.help3_body)) {
            Example(buildAnnotatedString {
                append("My budget 3000\nEgg 120\nBeef 750\ntotal = 120 + 750 = 870\nremaining = 3000 − 870 = ")
                withStyle(bold) { append("2130") }
            })
        }
        HelpCard(4, stringResource(R.string.help4_title), stringResource(R.string.help4_body)) {
            Example(buildAnnotatedString {
                withStyle(SpanStyle(color = ez.muted)) { append("Bazar 1:") }
                append("\nEgg 10\nBeef 20\ntotal = 10 + 20 = 30\n\n")
                withStyle(SpanStyle(color = ez.muted)) { append("Utility 1:") }
                append("\nGas 500\nNet 800\ntotal = 500 + 800 = 1300")
            })
        }
        HelpCard(5, stringResource(R.string.help5_title), stringResource(R.string.help5_body)) {
            Example(buildAnnotatedString {
                append("Egg "); withStyle(SpanStyle(color = ez.counted, fontWeight = FontWeight.SemiBold)) { append("120") }
                append("\nOil "); withStyle(SpanStyle(color = ez.muted, textDecoration = TextDecoration.LineThrough)) { append("180") }
                append("\ntotal = 120")
            })
        }
        HelpCard(6, stringResource(R.string.help6_title), stringResource(R.string.help6_body), dark = true) {
            val r = DarkEz.refs
            Example(
                buildAnnotatedString {
                    append("total = "); withStyle(SpanStyle(color = r[0])) { append("120") }; append(" + ")
                    withStyle(SpanStyle(color = r[1])) { append("750") }; append(" = ")
                    withStyle(SpanStyle(color = ez.yellow, fontWeight = FontWeight.Bold)) { append("870") }
                },
                bg = Color(0xFF262624),
                fg = Color(0xFFEDEDE8),
            )
        }
        HelpCard(7, stringResource(R.string.help7_title), stringResource(R.string.help7_body)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                WordBox("+", "total, sum\nমোট, যোগ", if (ez.dark) Color(0xFF2F3A2C) else Color(0xFFDDE3D3), Modifier.weight(1f))
                WordBox("−", "remaining, left\nবাকি, balance", if (ez.dark) Color(0xFF3D3522) else Color(0xFFF2E6B8), Modifier.weight(1f))
            }
            Example(AnnotatedString("5 km to m = 5000 m\n100 c to f = 212 f\n2 kg to lb = 4.41 lb\n1 bigha to katha = 20 katha"))
        }
        HelpCard(8, stringResource(R.string.help8_title), stringResource(R.string.help8_body)) {
            Example(AnnotatedString("=  +  −  ×  ÷  (  )  %"))
        }

        HelpCard(9, stringResource(R.string.help9_title), stringResource(R.string.help9_body)) {
            Example(AnnotatedString(listOf(R.string.take_photo, R.string.choose_image, R.string.drawing, R.string.grab_text)
                .map { "\u2022  " + stringResource(it) }.joinToString("\n")))
        }

        HelpCard(10, stringResource(R.string.help10_title), stringResource(R.string.help10_body)) {}
        HelpCard(11, stringResource(R.string.help11_title), stringResource(R.string.help11_body)) {}

        Column(
            Modifier.fillMaxWidth().background(ez.surface, RoundedCornerShape(18.dp)).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.help_more_title), style = MaterialTheme.typography.titleMedium, color = ez.ink)
            listOf(
                R.string.help_more_checklists to R.string.help_more_checklists_d,
                R.string.help_more_pin to R.string.help_more_pin_d,
                R.string.help_more_labels to R.string.help_more_labels_d,
                R.string.help_more_trash to R.string.help_more_trash_d,
                R.string.help_more_share to R.string.help_more_share_d,
                R.string.help_more_backup to R.string.help_more_backup_d,
                R.string.help_more_language to R.string.help_more_language_d,
            ).forEach { (t, d) ->
                Column {
                    Text(stringResource(t), fontWeight = FontWeight.Bold, fontSize = 14.sp, color = ez.ink)
                    Text(stringResource(d), fontSize = 13.sp, color = ez.muted)
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun HelpCard(n: Int, title: String, body: String, dark: Boolean = false, example: @Composable ColumnScope.() -> Unit) {
    val ez = Ez.colors
    val cardBg = if (dark) (if (ez.dark) Color(0xFF2A2A27) else Color(0xFF151515)) else ez.surface
    val fg = if (dark) Color(0xFFEDEDE8) else ez.ink
    val sub = if (dark) Color(0xFFD6D6D0) else ez.muted
    Column(
        Modifier.fillMaxWidth().background(cardBg, RoundedCornerShape(18.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(26.dp).background(if (dark) ez.yellow else ez.ink, CircleShape),
            ) {
                Text("$n", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = if (dark) Color(0xFF151515) else ez.onInk)
            }
            Spacer(Modifier.width(10.dp))
            Text(title, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = fg)
        }
        Text(body, fontSize = 13.5.sp, lineHeight = 20.sp, color = sub)
        example()
    }
}

@Composable
private fun Example(text: AnnotatedString, bg: Color = Ez.colors.ground, fg: Color = Ez.colors.ink) {
    Text(
        text,
        fontFamily = NoteFont,
        fontSize = 13.sp,
        lineHeight = 23.sp,
        color = fg,
        modifier = Modifier.fillMaxWidth().background(bg, RoundedCornerShape(10.dp)).padding(horizontal = 12.dp, vertical = 10.dp),
    )
}

@Composable
private fun WordBox(symbol: String, words: String, bg: Color, modifier: Modifier) {
    Column(modifier.background(bg, RoundedCornerShape(10.dp)).padding(10.dp)) {
        Text(symbol, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Ez.colors.ink)
        Text(words, fontSize = 13.sp, color = Ez.colors.ink)
    }
}
