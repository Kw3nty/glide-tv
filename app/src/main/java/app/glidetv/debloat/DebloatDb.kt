package app.glidetv.debloat

import app.glidetv.engine.PackageName
import app.glidetv.system.PlatformInfo
import org.json.JSONObject

data class ProfilePackage(val pkg: String, val active: Boolean, val note: String)

data class DeviceProfile(
    val id: String,
    val title: String,
    val os: String,
    val brand: String,
    val keys: Set<String>,
    val packages: List<ProfilePackage>,
)

/** Насколько часто пакет отключают на других ТВ: a — отключён, c — оставлен по выбору владельца. */
data class PackageStat(val active: Int, val commented: Int, val note: String) {
    val lists: Int get() = active + commented
}

/**
 * Списки владельцев ТВ из CleanYourTV (MIT). База содержит только рекомендации;
 * защитные правила и подтверждение действий остаются в приложении.
 */
class DebloatDb(
    val revision: String,
    val profiles: List<DeviceProfile>,
    val stats: Map<String, PackageStat>,
) {
    /** Лучший профиль для этого устройства или null, если модели в базе нет. */
    fun match(p: PlatformInfo): DeviceProfile? {
        val model = p.model.lowercase()
        val modelCompact = model.replace(" ", "").replace("_", "-")
        val device = p.device.lowercase()
        val product = p.product.lowercase()
        val brand = p.brand.lowercase()
        val manufacturer = p.manufacturer.lowercase()

        return profiles.map { prof ->
            var score = 0
            if (device.isNotEmpty() && device in prof.keys) score += 4
            if (model in prof.keys || modelCompact in prof.keys) score += 4
            if (product.isNotEmpty() && product in prof.keys) score += 3
            if (prof.brand == brand || prof.brand == manufacturer) score += 1
            prof to score
        }.filter { it.second >= 4 }
            .maxByOrNull { it.second }
            ?.first
    }

    companion object {
        fun parse(text: String): DebloatDb {
            val root = JSONObject(text)
            val profilesJson = root.getJSONArray("profiles")
            require(profilesJson.length() in 1..2500)
            val counts = HashMap<String, IntArray>()
            val ids = HashSet<String>()
            val profiles = (0 until profilesJson.length()).map { i ->
                val o = profilesJson.getJSONObject(i)
                val keysJson = o.getJSONArray("keys")
                val pkgsJson = o.getJSONArray("pkgs")
                require(pkgsJson.length() in 1..1500 && keysJson.length() <= 100)
                val seen = HashSet<String>()
                DeviceProfile(
                    id = o.getString("id").also { require(it.isNotBlank() && ids.add(it)) },
                    title = o.getString("title").also { require(it.length in 1..512) },
                    os = o.getString("os"),
                    brand = o.getString("brand"),
                    keys = (0 until keysJson.length()).map { keysJson.getString(it) }.toSet(),
                    packages = (0 until pkgsJson.length()).map { j ->
                        val a = pkgsJson.getJSONArray(j)
                        val pkg = a.getString(0)
                        val state = a.get(1)
                        require(a.length() == 3 && pkg.length <= 255 && PackageName.isValid(pkg) && seen.add(pkg))
                        require(state == 0 || state == 1)
                        counts.getOrPut(pkg) { IntArray(2) }[state as Int]++
                        ProfilePackage(pkg, state == 1, a.getString(2).also { require(it.length <= 320) })
                    },
                )
            }
            val statsJson = root.getJSONObject("packages")
            require(statsJson.length() == counts.size && counts.size <= 20_000)
            val stats = HashMap<String, PackageStat>(statsJson.length())
            statsJson.keys().forEach { k ->
                val o = statsJson.getJSONObject(k)
                val totals = counts.getValue(k)
                require(o.get("a") == totals[1] && o.get("c") == totals[0])
                stats[k] = PackageStat(totals[1], totals[0], o.getString("n").also { require(it.length <= 320) })
            }
            return DebloatDb(root.getString("revision"), profiles, stats)
        }
    }
}
