package com.v8td.allclear.data

import android.content.Context
import com.v8td.allclear.util.AppSettings

/**
Результат запроса погоды: данные + признак «устаревший кэш» + текст причины.
Статус приходит вместе с результатом, а не через общую настройку.
*/
data class WeatherResult(
    val data: WeatherData?,
    val isStale: Boolean,
    val error: String? = null
)

/**
Репозиторий погоды — единая точка получения данных.
Логика: свежий кэш → сеть (выбранный провайдер, при отказе резервные) →
сохранение → при неудаче устаревший кэш.
MET Norway в фоне автоматически заменяется на Open-Meteo (правила API).
METAR не даёт прогноз — прогноз долистывается от Open-Meteo.
Резервная цепочка: выбранный → Open-Meteo → MET Norway.
OWM без ключа: НЕ ошибка — тихо идём по резервной цепочке с пометкой.
AQI: после успешной погоды отдельный запрос; сохраняется в кэш вместе с погодой,
поэтому карточка качества воздуха не пустеет при возврате из кэша.
Держим applicationContext (репозиторий живёт дольше Activity).
*/
class WeatherRepository(context: Context) {

    companion object {
        const val PROVIDER_OPEN_METEO = "open_meteo"
        const val PROVIDER_MET_NORWAY = "met_norway"
        const val PROVIDER_METAR = "metar"
        const val PROVIDER_OWM = "owm"
    }

    private val appContext = context.applicationContext
    private val settings = AppSettings(appContext)
    private val cache = WeatherCache(appContext)

    fun getSelectedProviderId(): String = settings.providerId

    fun setSelectedProvider(providerId: String) {
        settings.providerId = providerId
    }

    fun setOwmApiKey(key: String) {
        settings.owmApiKey = key
    }

    fun getOwmApiKey(): String = settings.owmApiKey

    /** Смена аэродрома: сбрасываем ТОЛЬКО кэш METAR, остальные города не трогаем. */
    suspend fun setMetarIcao(icao: String) {
        val old = settings.metarIcao
        settings.metarIcao = icao
        if (!old.equals(icao, ignoreCase = true)) cache.clearProvider(PROVIDER_METAR)
    }

    fun getMetarIcao(): String = settings.metarIcao

    fun getLastError(): String? = settings.lastError

    fun getLastUpdateTime(): Long = settings.lastUpdateTime

    fun createProvider(providerId: String): WeatherProvider = when (providerId) {
        PROVIDER_OPEN_METEO -> OpenMeteoProvider()
        PROVIDER_MET_NORWAY -> MetNorwayProvider()
        PROVIDER_METAR -> MetarProvider()
        PROVIDER_OWM -> OpenWeatherMapProvider(getOwmApiKey())
        else -> OpenMeteoProvider()
    }

    suspend fun getWeather(
        lat: Double,
        lon: Double,
        forceRefresh: Boolean = false,
        isBackground: Boolean = false
    ): WeatherResult {
        val selected = getSelectedProviderId()
        val effectiveId = if (isBackground && selected == PROVIDER_MET_NORWAY) {
            PROVIDER_OPEN_METEO
        } else selected
        val owmNoKey = effectiveId == PROVIDER_OWM && getOwmApiKey().isBlank()
        if (!forceRefresh) {
            cache.load(effectiveId, lat, lon)?.let {
                return WeatherResult(it, false)
            }
        }
        // Резервная цепочка провайдеров
        val chain = mutableListOf(effectiveId)
        for (id in listOf(PROVIDER_OPEN_METEO, PROVIDER_MET_NORWAY)) {
            if (id != effectiveId) chain.add(id)
        }
        val errors = StringBuilder()
        if (owmNoKey) errors.append("OpenWeatherMap: ключ не задан; ")
        for (id in chain) {
            if (id == PROVIDER_OWM && getOwmApiKey().isBlank()) continue
            val data = fetchFromNetwork(id, lat, lon)
            if (data != null) {
                // AQI отдельным запросом; null = карточка с прочерками, погода не страдает.
                val aqi = AirQualityProvider().getAirQuality(lat, lon)
                val full = if (aqi != null) data.copy(airQuality = aqi) else data
                cache.save(effectiveId, lat, lon, full)
                settings.lastUpdateTime = System.currentTimeMillis()
                settings.lastError = null
                val note = when {
                    id != effectiveId && owmNoKey ->
                        "OpenWeatherMap: ключ не задан — резервный источник: ${createProvider(id).name}"
                    id != effectiveId -> "резервный источник: ${createProvider(id).name}"
                    else -> null
                }
                return WeatherResult(full, false, note)
            }
            errors.append(createProvider(id).name).append(": отказ; ")
            if (id == PROVIDER_OPEN_METEO) {
                OpenMeteoProvider.lastDebugError?.let { errors.append(it).append("; ") }
            }
        }
        cache.load(effectiveId, lat, lon, WeatherCache.STALE_CACHE_AGE_MS)?.let { stale ->
            val msg = "Нет свежих данных, показаны сохранённые. " + errors
            settings.lastError = msg
            return WeatherResult(stale, true, msg)
        }
        val msg = "Не удалось получить данные. " + errors
        settings.lastError = msg
        return WeatherResult(null, false, msg)
    }

    private suspend fun fetchFromNetwork(
        providerId: String,
        lat: Double,
        lon: Double
    ): WeatherData? {
        if (providerId == PROVIDER_METAR) {
            val metar = MetarProvider()
            val icao = getMetarIcao()
            val current = if (icao.isNotBlank()) {
                metar.getWeatherByIcao(icao)
            } else {
                metar.getWeather(lat, lon)
            } ?: return null
            val forecast = OpenMeteoProvider().getWeather(lat, lon)
            return if (forecast != null) {
                current.copy(
                    dailyForecast = forecast.dailyForecast,
                    hourlyForecast = forecast.hourlyForecast,
                    sunrise = forecast.sunrise,
                    sunset = forecast.sunset,
                    uvIndex = current.uvIndex ?: forecast.uvIndex,
                    // ПЛИТКИ +5: пояс города берём из прогноза Open-Meteo;
                    // высота — станции METAR, а если её нет — из Open-Meteo.
                    utcOffsetSeconds = forecast.utcOffsetSeconds,
                    elevationMeters = current.elevationMeters ?: forecast.elevationMeters
                )
            } else current
        }
        return createProvider(providerId).getWeather(lat, lon)
    }

    suspend fun clearCache() = cache.clearAll()

    suspend fun cacheAgeMs(lat: Double, lon: Double): Long? {
        val id = getSelectedProviderId()
        return cache.ageMs(id, lat, lon)
    }
}
