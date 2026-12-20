package io.github.kaptanlimonata.iz.data.location

import android.content.Context
import io.github.kaptanlimonata.iz.domain.Districts

/**
 * The embedded districts.bin (Türkiye's districts, COD-AB, CC BY-IGO; architecture/tracking.md section 1), read once
 * per process. The import and the place screen take it from here; "hakkında" shows its [Districts.source],
 * [Districts.license] and [Districts.validFrom].
 */
object DistrictsAsset {
    @Volatile private var cached: Districts? = null

    fun get(context: Context): Districts =
        cached ?: synchronized(this) {
            cached ?: context.applicationContext.assets.open("districts.bin").use { Districts.read(it.readBytes()) }.also { cached = it }
        }
}
