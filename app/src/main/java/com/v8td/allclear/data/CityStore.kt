package com.v8td.allclear.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Город в списке пользователя.
 * isAuto = true — «Текущее местоположение» (координаты обновляет LocationHelper).
 */
data class City(
    val id: String,
    var name: String,
    var region: String?,
    var lat: Double,
    var lon: Double,
    val isAuto: Boolean = false
)

/**
 * Хранилище списка городов в JSON-файле cities.json.
 * Максимум 10 городов (включая авто-город). Порядок в файле = порядок страниц.
 *
 * Потокобезопасность: все изменяющие операции — под Mutex (корутины),
 * доступ к списку в памяти — под общим замком (чтения с главной线程 тоже).
 * Запись файла идёт по снимку списка, чтобы не держать замок на дисковом IO.
 */
class CityStore(private val context: Context) {

    companion object {
        const val MAX_CITIES = 10
        private const val FILE_NAME = "cities.json"
        private const val DUPLICATE_RADIUS_KM = 2.0
    }

    private val file: File get() = File(context.filesDir, FILE_NAME)
    private val cities = mutableListOf<City>()
    private val lock = Any()
    private val mutex = Mutex()
    private var loaded = false

    /** Загрузить список из файла (один раз, защищено от двойного чтения). */
    suspend fun load(): List<City> = mutex.withLock {
        withContext(Dispatchers.IO) {
            if (loaded) return@withContext snapshot()
            val parsed = mutableListOf<City>()
            try {
                if (file.exists()) {
                    val arr = JSONArray(file.readText())
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        parsed.add(
                            City(
                                id = o.getString("id"),
                                name = o.getString("name"),
                                region = o.optString("region").takeIf { it.isNotEmpty() },
                                lat = o.getDouble("lat"),
                                lon = o.getDouble("lon"),
                                isAuto = o.optBoolean("isAuto", false)
                            )
                        )
                    }
                }
            } catch (e: Exception) {
                parsed.clear() // повреждённый файл начинаем заново
            }
            synchronized(lock) {
                cities.clear()
                cities.addAll(parsed)
                loaded = true
            }
            snapshot()
        }
    }

    private fun snapshot(): List<City> = synchronized(lock) { cities.toList() }

    private suspend fun persist() {
        val snap = snapshot()
        withContext(Dispatchers.IO) {
            try {
                val arr = JSONArray()
                snap.forEach { c ->
                    arr.put(JSONObject().apply {
                        put("id", c.id)
                        put("name", c.name)
                        put("region", c.region ?: "")
                        put("lat", c.lat)
                        put("lon", c.lon)
                        put("isAuto", c.isAuto)
                    })
                }
                file.writeText(arr.toString())
            } catch (e: Exception) {
                // диск недоступен — список в памяти остаётся рабочим
            }
        }
    }

    fun getAll(): List<City> = snapshot()

    fun count(): Int = synchronized(lock) { cities.size }

    fun getById(id: String): City? = synchronized(lock) { cities.find { it.id == id } }

    fun getAutoCity(): City? = synchronized(lock) { cities.find { it.isAuto } }

    /** Создать или обновить авто-город (первая страница). */
    suspend fun upsertAutoCity(name: String, region: String?, lat: Double, lon: Double): City =
        mutex.withLock {
            val city = synchronized(lock) {
                val existing = cities.find { it.isAuto }
                if (existing != null) {
                    existing.name = name
                    existing.region = region
                    existing.lat = lat
                    existing.lon = lon
                    existing
                } else {
                    City(
                        id = "auto",
                        name = name,
                        region = region,
                        lat = lat,
                        lon = lon,
                        isAuto = true
                    ).also { cities.add(0, it) }
                }
            }
            persist()
            city
        }

    /** Добавить город. null если лимит достигнут или дубликат ближе 2 км. */
    suspend fun addCity(name: String, region: String?, lat: Double, lon: Double): City? =
        mutex.withLock {
            val snap = snapshot()
            if (snap.size >= MAX_CITIES) return@withLock null
            val duplicate = snap.any { distanceKm(it.lat, it.lon, lat, lon) < DUPLICATE_RADIUS_KM }
            if (duplicate) return@withLock null
            val city = City(
                id = UUID.randomUUID().toString(),
                name = name,
                region = region,
                lat = BaseWeatherProvider.roundCoord(lat),
                lon = BaseWeatherProvider.roundCoord(lon)
            )
            synchronized(lock) { cities.add(city) }
            persist()
            city
        }

    /** Удалить город по id (авто-город удалить нельзя). */
    suspend fun removeCity(id: String): Boolean = mutex.withLock {
        val removed = synchronized(lock) {
            val city = cities.find { it.id == id } ?: return@synchronized false
            if (city.isAuto) return@synchronized false
            cities.remove(city)
        }
        if (removed) persist()
        removed
    }

    /** Убрать авто-город (тумблер автоопределения выключен). */
    suspend fun removeAutoCity() = mutex.withLock {
        synchronized(lock) { cities.removeAll { it.isAuto } }
        persist()
    }

    /** Переставить город (для будущего экрана управления городами). */
    suspend fun move(fromIndex: Int, toIndex: Int) = mutex.withLock {
        synchronized(lock) {
            if (fromIndex !in cities.indices || toIndex !in cities.indices) return@synchronized
            val c = cities.removeAt(fromIndex)
            cities.add(toIndex, c)
        }
        persist()
    }

    /** Расстояние по гаверсинусам, км — честно одинаково на любых широтах. */
    private fun distanceKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLon / 2) * sin(dLon / 2)
        return 2 * r * atan2(sqrt(a), sqrt(1 - a))
    }
}
