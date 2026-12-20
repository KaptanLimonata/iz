package io.github.kaptanlimonata.iz.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.kaptanlimonata.iz.ui.design.IzCard
import io.github.kaptanlimonata.iz.ui.design.IzColor
import io.github.kaptanlimonata.iz.ui.design.Page
import io.github.kaptanlimonata.iz.ui.design.SectionTitle
import io.github.kaptanlimonata.iz.ui.design.style

/**
 * What İz reads from Health Connect and why: Health Connect links here from its permission screens
 * (`VIEW_PERMISSION_USAGE` with `HEALTH_PERMISSIONS`, `androidx.health.ACTION_SHOW_PERMISSIONS_RATIONALE`); without this
 * screen Health Connect refuses every read.
 */
@Composable
fun HealthRationalePage(onBack: () -> Unit) {
    Page(title = "Sağlık verisi", subtitle = "İz neyi, ne için okur", onBack = onBack) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 40.dp)) {
            Text(
                "İz, Health Connect'ten yalnız okur; hiçbir şey yazmaz. Okunan veri yalnız senin bilgisayarına gider; İz başka hiçbir yere bağlanmaz.",
                style = style("note", IzColor.textDim), modifier = Modifier.padding(bottom = 14.dp),
            )
            for ((what, why) in listOf(
                "Uyku" to "Saatin ölçtüğü uyku; uyku sayfasında \"yatakta\" geçen sürenin yanında \"uyku\" olarak ve uykuya dalma süresinde.",
                "Adım" to "Günlük adım sayısı; günün gökte ve adım sayfasında görünür.",
            )) {
                IzCard {
                    Text(what, style = style("rowTitle"))
                    Text(why, style = style("rowMeta", IzColor.textDim), modifier = Modifier.padding(top = 4.dp))
                }
                Spacer(Modifier.padding(top = 8.dp))
            }
            SectionTitle("Vazgeçmek", Modifier.padding(top = 8.dp))
            Text(
                "İzinleri Health Connect'in ayarlarından istediğin an kapatabilirsin; İz o andan sonra okumaz, önceden okunan kayıtlar İz'de kalır.",
                style = style("note", IzColor.textDim),
            )
        }
    }
}
