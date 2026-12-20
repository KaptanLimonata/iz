package io.github.kaptanlimonata.iz.ui.field

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp
import io.github.kaptanlimonata.iz.ui.design.IzCard
import io.github.kaptanlimonata.iz.ui.design.IzColor
import io.github.kaptanlimonata.iz.ui.design.IzFields
import io.github.kaptanlimonata.iz.ui.design.LocalFeedback
import io.github.kaptanlimonata.iz.ui.design.SectionTitle
import io.github.kaptanlimonata.iz.ui.design.style
import io.github.kaptanlimonata.iz.ui.relations.RelationKind

/** The relations a field takes part in (design data.js LINKS): each kind whose two fields include [fieldKey]. */
internal fun linksOf(fieldKey: String): List<RelationKind> = RelationKind.entries.filter { it.a == fieldKey || it.b == fieldKey }

/**
 * A field page's "Bağlar · öteki alanlarla" (screens.md "'Bağlar' satırı", components.md, style.css `.linkchip`): one row
 * per relation of the field, the two fields' colours joined by a line, the relation's name and "›"; a tap opens it.
 * Nothing shows for a field without relations.
 */
@Composable
fun FieldLinks(fieldKey: String, onOpen: (RelationKind) -> Unit) {
    val kinds = linksOf(fieldKey)
    if (kinds.isEmpty()) return
    val feedback = LocalFeedback.current
    Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        SectionTitle("Bağlar", Modifier.weight(1f))
        Text("öteki alanlarla", style = style("rowMeta", IzColor.textFaint))
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (k in kinds) {
            val a = IzFields.all.getValue(k.a); val b = IzFields.all.getValue(k.b)
            IzCard(onClick = { feedback.moment("open"); onOpen(k) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Canvas(Modifier.width(34.dp).height(12.dp)) {
                        val y = size.height / 2
                        drawLine(Brush.horizontalGradient(listOf(a.color, b.color)), Offset(4.dp.toPx(), y), Offset(size.width - 4.dp.toPx(), y), 1.dp.toPx())
                        drawCircle(a.color, 3.dp.toPx(), Offset(4.dp.toPx(), y)); drawCircle(b.color, 3.dp.toPx(), Offset(size.width - 4.dp.toPx(), y))
                    }
                    Text(k.title, style = style("rowTitle"), modifier = Modifier.weight(1f).padding(start = 10.dp))
                    Text("›", style = style("rowTitle", IzColor.textFaint))
                }
            }
        }
    }
}
