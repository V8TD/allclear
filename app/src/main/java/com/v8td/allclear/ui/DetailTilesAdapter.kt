package com.v8td.allclear.ui

import android.content.Context
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.v8td.allclear.R
import com.v8td.allclear.data.WeatherData
import com.v8td.allclear.databinding.ItemDetailTileBinding
import com.v8td.allclear.util.WeatherFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Плитки карточки «Подробности» (сетка 2 колонки).
 * ПЛИТКИ +5: восход, закат, долгота дня, часовой пояс, высота (13 плиток).
 * ИКОНКИ: собственный набор ic_tile_* в линейном стиле WM8 (высота — горы+волны).
 * Порядок пока фиксированный; перетаскивание и скрытие — Этап 7.
 * Нет данных — прочерк.
 */
class DetailTilesAdapter(private val context: Context) :
    RecyclerView.Adapter<DetailTilesAdapter.Holder>() {

    private data class Tile(val label: String, val value: String, val icon: Int)

    private val tiles = mutableListOf<Tile>()

    fun submit(data: WeatherData?) {
        tiles.clear()
        if (data != null) {
            tiles.add(Tile(
                context.getString(R.string.wind),
                WeatherFormat.windCompact(context, data.windSpeed, data.windDirection) +
                    (data.windGust?.let {
                        " · " + context.getString(R.string.wind_gusts) + " " +
                            WeatherFormat.wind(context, it)
                    } ?: ""),
                R.drawable.ic_tile_wind
            ))
            tiles.add(Tile(
                context.getString(R.string.humidity),
                WeatherFormat.percent(data.humidity),
                R.drawable.ic_tile_humidity
            ))
            tiles.add(Tile(
                context.getString(R.string.pressure),
                WeatherFormat.pressure(context, data.pressure),
                R.drawable.ic_tile_pressure
            ))
            tiles.add(Tile(
                context.getString(R.string.precipitation),
                WeatherFormat.percent(data.precipitationProb),
                R.drawable.ic_tile_precip
            ))
            tiles.add(Tile(
                context.getString(R.string.uv_index),
                WeatherFormat.uv(context, data.uvIndex),
                R.drawable.ic_tile_uv
            ))
            tiles.add(Tile(
                context.getString(R.string.visibility),
                WeatherFormat.visibility(context, data.visibility),
                R.drawable.ic_tile_visibility
            ))
            tiles.add(Tile(
                context.getString(R.string.dew_point),
                WeatherFormat.dewPoint(context, data.dewPoint),
                R.drawable.ic_tile_dewpoint
            ))
            tiles.add(Tile(
                context.getString(R.string.feels_like),
                WeatherFormat.temp(context, data.feelsLike),
                R.drawable.ic_tile_feelslike
            ))
            // --- ПЛИТКИ +5 ---
            tiles.add(Tile(
                context.getString(R.string.sunrise),
                cityTime(data.sunrise, data),
                R.drawable.ic_tile_sunrise
            ))
            tiles.add(Tile(
                context.getString(R.string.sunset),
                cityTime(data.sunset, data),
                R.drawable.ic_tile_sunset
            ))
            tiles.add(Tile(
                context.getString(R.string.day_length),
                dayLength(data),
                R.drawable.ic_tile_daylength
            ))
            tiles.add(Tile(
                context.getString(R.string.time_zone),
                utcLabel(data.utcOffsetSeconds),
                R.drawable.ic_tile_timezone
            ))
            tiles.add(Tile(
                context.getString(R.string.elevation),
                elevationLabel(data.elevationMeters),
                R.drawable.ic_tile_elevation
            ))
        }
        notifyDataSetChanged()
    }

    private fun dash(): String = context.getString(R.string.no_data)

    /** Часовой пояс города; если провайдер не отдал — пояс телефона (как раньше). */
    private fun cityTimeZone(data: WeatherData): TimeZone {
        val off = data.utcOffsetSeconds ?: return TimeZone.getDefault()
        val abs = Math.abs(off)
        val sign = if (off < 0) "-" else "+"
        return TimeZone.getTimeZone(
            String.format(Locale.US, "GMT%s%02d:%02d", sign, abs / 3600, (abs % 3600) / 60)
        )
    }

    /** Восход/закат в ЛОКАЛЬНОМ времени города, а не телефона. */
    private fun cityTime(ms: Long, data: WeatherData): String {
        if (ms <= 0L) return dash()
        val sdf = SimpleDateFormat("HH:mm", Locale.getDefault())
        sdf.timeZone = cityTimeZone(data)
        return sdf.format(Date(ms))
    }

    private fun dayLength(data: WeatherData): String {
        if (data.sunrise <= 0L || data.sunset <= data.sunrise) return dash()
        val totalMin = Math.round((data.sunset - data.sunrise) / 60000.0).toInt()
        return context.getString(R.string.day_length_format, totalMin / 60, totalMin % 60)
    }

    private fun utcLabel(offSec: Int?): String {
        if (offSec == null) return dash()
        val abs = Math.abs(offSec)
        val h = abs / 3600
        val m = (abs % 3600) / 60
        val sign = if (offSec < 0) "-" else "+"
        return if (m == 0) "UTC$sign$h" else String.format(Locale.US, "UTC%s%d:%02d", sign, h, m)
    }

    private fun elevationLabel(meters: Double?): String {
        if (meters == null || meters.isNaN()) return dash()
        return "${Math.round(meters)} " + context.getString(R.string.unit_m)
    }

    override fun getItemCount(): Int = tiles.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        return Holder(
            ItemDetailTileBinding.inflate(LayoutInflater.from(context), parent, false)
        )
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val tile = tiles[position]
        holder.binding.tileLabel.text = tile.label
        holder.binding.tileValue.text = tile.value
        holder.binding.tileIcon.setImageResource(tile.icon)
    }

    class Holder(val binding: ItemDetailTileBinding) :
        RecyclerView.ViewHolder(binding.root)
}
