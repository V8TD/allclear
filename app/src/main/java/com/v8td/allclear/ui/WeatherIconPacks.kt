package com.v8td.allclear.ui

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import androidx.core.content.ContextCompat
import com.v8td.allclear.R

/**
 * Выбираемые наборы иконок (этап 6). Дефолт = MIUI (цветные векторы).
 * Erik Flowers — шрифт weathericons.ttf, коды глифов = официальные алиасы wi-yahoo-<code>.
 * QWeather — шрифт qweather-icons.ttf, коды глифов из qweather-icons.css;
 * соответствие нашим грубым кодам Yahoo (градации позже через WMO по колонкам).
 * Если шрифт не положен в assets — тихо возвращаем цветную векторную иконку (не падаем).
 * Атрибуция: assets/licenses/NOTICE.txt (Erik OFL 1.1 / QWeather CC BY 4.0).
 */
object WeatherIconPacks {

    const val PACK_MIUI = "miui"
    const val PACK_ERIK = "erik"
    const val PACK_QWEATHER = "qweather"
    private const val KEY = "icon_pack"

    private val faces = mutableMapOf<String, Typeface?>()

    fun currentPack(context: Context): String =
        context.getSharedPreferences("allclear_settings", Context.MODE_PRIVATE)
            .getString(KEY, PACK_MIUI) ?: PACK_MIUI

    fun setPack(context: Context, pack: String) {
        context.getSharedPreferences("allclear_settings", Context.MODE_PRIVATE)
            .edit().putString(KEY, pack).apply()
    }

    private fun typeface(context: Context, pack: String): Typeface? {
        if (faces.containsKey(pack)) return faces[pack]
        val asset = when (pack) {
            PACK_ERIK -> "fonts/weathericons.ttf"
            PACK_QWEATHER -> "fonts/qweather-icons.ttf"
            else -> null
        }
        val tf = if (asset == null) null else try {
            Typeface.createFromAsset(context.assets, asset)
        } catch (e: Exception) {
            null
        }
        faces[pack] = tf
        return tf
    }

    /** Глиф Erik = официальный wi-yahoo-<code>; 3200 (нет данных) → wi-na, не «звёзды». */
    private fun erikGlyph(code: Int): Int = when (code) {
        0 -> 0xf056; 1 -> 0xf00e; 2 -> 0xf073; 3, 4 -> 0xf01e
        5, 6, 7 -> 0xf017; 8 -> 0xf015; 9 -> 0xf01a; 10 -> 0xf015
        11, 12 -> 0xf01a; 13 -> 0xf01b; 14 -> 0xf00a; 15 -> 0xf064
        16 -> 0xf01b; 17 -> 0xf015; 18 -> 0xf017; 19 -> 0xf063
        20 -> 0xf014; 21 -> 0xf021; 22 -> 0xf062; 23, 24 -> 0xf050
        25 -> 0xf076; 26 -> 0xf013; 27 -> 0xf031; 28 -> 0xf002
        29 -> 0xf031; 30 -> 0xf002; 31 -> 0xf02e; 32 -> 0xf00d
        33 -> 0xf083; 34 -> 0xf00c; 35 -> 0xf017; 36 -> 0xf072
        37, 38, 39 -> 0xf00e; 40 -> 0xf01a; 41 -> 0xf064; 42 -> 0xf01b
        43 -> 0xf064; 44 -> 0xf00c; 45 -> 0xf00e; 46 -> 0xf01b; 47 -> 0xf00e
        else -> 0xf07b
    }

    /** Глиф QWeather по нашему грубому коду Yahoo (день/ночь уже зашиты в код). */
    private fun qweatherGlyph(code: Int): Int = when (code) {
        32 -> 0xf101; 36 -> 0xf144; 31 -> 0xf106
        34 -> 0xf103; 33 -> 0xf108; 30, 44 -> 0xf104; 29 -> 0xf109
        28 -> 0xf102; 27 -> 0xf107; 26 -> 0xf105
        9 -> 0xf113; 11, 40 -> 0xf10a; 12 -> 0xf110
        5, 6, 7, 17, 18 -> 0xf124; 8, 10 -> 0xf117; 35 -> 0xf10e
        13 -> 0xf127; 14 -> 0xf120; 15, 43 -> 0xf123; 16, 41, 46 -> 0xf121
        42 -> 0xf126
        19 -> 0xf132; 20 -> 0xf12f; 21, 22 -> 0xf130; 23, 24 -> 0xf146
        25 -> 0xf145
        0, 1, 2, 3, 4, 37, 38, 39, 45, 47 -> 0xf10c
        else -> 0xf146
    }

    /** Drawable для колонки: выбранный набор или цветная векторная иконка. */
    fun drawableFor(context: Context, code: Int, fallbackRes: Int): Drawable? {
        val pack = currentPack(context)
        if (pack != PACK_MIUI) {
            val tf = typeface(context, pack)
            val cp = if (pack == PACK_ERIK) erikGlyph(code) else qweatherGlyph(code)
            if (tf != null && cp != 0) {
                return FontIconDrawable(
                    tf, String(Character.toChars(cp)),
                    ContextCompat.getColor(context, R.color.tile_content)
                )
            }
        }
        return if (fallbackRes == 0) null else ContextCompat.getDrawable(context, fallbackRes)
    }
}
