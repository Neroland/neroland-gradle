package za.co.neroland.gradle

import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import org.gradle.api.GradleException
import java.io.File

// Build-time datapack/asset rewrites for Minecraft lines older than the source state. JsonSlurper/JsonOutput
// are Groovy's (always shipped with Gradle), so the output is byte-identical to the per-repo scripts.

@Suppress("UNCHECKED_CAST")
fun jsonMap(v: Any?): MutableMap<String, Any?> = v as MutableMap<String, Any?>

fun relPath(root: File, f: File): String = root.toPath().relativize(f.toPath()).toString().replace('\\', '/')

fun writePrettyJson(dst: File, value: Any?) {
    dst.parentFile.mkdirs()
    dst.writeText(JsonOutput.prettyPrint(JsonOutput.toJson(value)), Charsets.UTF_8)
}

/** Short-form ingredient ("id" / "#tag" / list) -> the pre-1.21.2 object form. */
fun legacyIngredient(v: Any?): Any? {
    if (v is String) {
        return if (v.startsWith("#")) linkedMapOf("tag" to v.substring(1)) else linkedMapOf("item" to v)
    }
    return if (v is List<*>) v.map { legacyIngredient(it) } else v
}

/** `inventory_changed` item predicates with a single "items" string -> the pre-1.20.5 list / tag form. */
private fun legacyInventoryChanged(json: MutableMap<String, Any?>) {
    (json["criteria"] as Map<*, *>?)?.values?.forEach { c ->
        val criterion = jsonMap(c)
        if (criterion["trigger"] == "minecraft:inventory_changed") {
            (jsonMap(criterion["conditions"])["items"] as List<*>?)?.forEach { p ->
                val predicate = jsonMap(p)
                val items = predicate["items"]
                if (items is String) {
                    if (items.startsWith("#")) {
                        predicate.remove("items")
                        predicate["tag"] = items.substring(1)
                    } else {
                        predicate["items"] = listOf(items)
                    }
                }
            }
        }
    }
}

/**
 * Writes every `data/<ns>/recipe/<..>.json` under [base] to [outDir] in the pre-1.21.2 ingredient form (and, with
 * [legacyResult], the pre-1.20.5 result form plus, when enabled, the recipe-unlock advancements).
 */
fun writeLegacyRecipes(base: File, outDir: File, legacyResult: Boolean, spec: LegacyRecipesSpec) {
    val slurper = JsonSlurper()
    val recipePath = Regex("""data/[^/]+/recipe/.+\.json""")
    val recipeUnlockPath = Regex("""data/[^/]+/advancement/recipes/.+\.json""")
    base.walkTopDown().filter { it.isFile }.forEach { f ->
        val rel = relPath(base, f)
        val recipe = recipePath.matches(rel)
        val recipeUnlock = spec.unlocks && legacyResult && recipeUnlockPath.matches(rel)
        if (!recipe && !recipeUnlock) {
            return@forEach
        }
        val json = jsonMap(slurper.parse(f))
        if (recipeUnlock) {
            legacyInventoryChanged(json)
        }
        val key = json["key"]
        if (key is Map<*, *>) {
            json["key"] = jsonMap(key).mapValuesTo(LinkedHashMap()) { legacyIngredient(it.value) }
        }
        val ingredients = json["ingredients"]
        if (ingredients is List<*>) {
            json["ingredients"] = ingredients.map { legacyIngredient(it) }
        }
        spec.ingredientKeys.forEach { k ->
            if (json[k] != null) {
                json[k] = legacyIngredient(json[k])
            }
        }
        val result = json["result"]
        if (legacyResult && result is Map<*, *> && result["id"] is String) {
            val r = jsonMap(result)
            if (json["type"] in listOf<Any?>("minecraft:smelting", "minecraft:blasting", "minecraft:smoking",
                            "minecraft:campfire_cooking")) {
                json["result"] = r["id"]
            } else {
                r["item"] = r.remove("id")
            }
        }
        if (recipe) {
            spec.transforms.forEach { it.apply(json, ::legacyIngredient) }
        }
        writePrettyJson(File(outDir, rel), json)
    }
}

/** Advancement background asset ids -> pre-1.21.5 full texture paths. */
fun writeLegacyAdvancements(base: File, outDir: File) {
    val slurper = JsonSlurper()
    val advancementPath = Regex("""data/[^/]+/advancement/.+\.json""")
    base.walkTopDown().filter { it.isFile }.forEach { f ->
        val rel = relPath(base, f)
        if (!advancementPath.matches(rel)) {
            return@forEach
        }
        val json = jsonMap(slurper.parse(f))
        val display = json["display"]
        val bg = if (display is Map<*, *>) display["background"] else null
        if (bg !is String || bg.endsWith(".png")) {
            return@forEach
        }
        val ns = if (bg.contains(':')) bg.substring(0, bg.indexOf(':')) else "minecraft"
        val path = if (bg.contains(':')) bg.substring(bg.indexOf(':') + 1) else bg
        jsonMap(display)["background"] = "$ns:textures/$path.png"
        writePrettyJson(File(outDir, rel), json)
    }
}

/** Below 1.21.4: one `models/item/<id>.json` (parent only) per 1.21.4+ `items/<id>.json` that has no model yet. */
fun writeLegacyItemModels(assets: File, destination: File, modId: String) {
    val models = File(destination, "assets/$modId/models/item")
    models.mkdirs()
    (File(assets, "items").listFiles() ?: emptyArray()).filter { it.name.matches(Regex(""".*\.json""")) }.forEach { definition ->
        if (!File(assets, "models/item/${definition.name}").isFile) {
            val model = jsonMap(jsonMap(JsonSlurper().parse(definition))["model"])
            val parent = model["model"]
            if (model["type"] != "minecraft:model" || !(parent is String && parent.startsWith("$modId:block/"))) {
                throw GradleException("Unsupported legacy item model: ${definition.name}")
            }
            File(models, definition.name).writeText(JsonOutput.toJson(mapOf("parent" to parent)))
        }
    }
}

/**
 * Below 1.20.5 a loot `match_tool` predicate names enchantments as {"enchantments": [{"enchantment": ..}]}
 * instead of the 1.20.5+ item sub-predicate form the shared files use. Rewrites one parsed loot table in place.
 */
fun legacyMatchTool(value: Any?) {
    if (value is Map<*, *>) {
        val m = jsonMap(value)
        if (m["condition"] == "minecraft:match_tool" && m["predicate"] is Map<*, *>) {
            val tools = jsonMap(m["predicate"])
            val ids = tools["items"]
            if (ids is String) {
                if (ids.startsWith("#")) {
                    tools.remove("items")
                    tools["tag"] = ids.substring(1)
                } else {
                    tools["items"] = listOf(ids)
                }
            }
            val enchantments = (tools.remove("predicates") as Map<*, *>?)?.get("minecraft:enchantments")
            if (enchantments != null) {
                tools["enchantments"] = (enchantments as List<*>).map { predicate ->
                    val p = jsonMap(predicate)
                    if (p["enchantments"] is String) {
                        p["enchantment"] = p.remove("enchantments")
                    }
                    p
                }
            }
        }
        m.values.toList().forEach { legacyMatchTool(it) }
    } else if (value is List<*>) {
        value.forEach { legacyMatchTool(it) }
    }
}

/** Rewrites pack.mcmeta to the 1.20.x `pack_format` + `supported_formats` shape. */
fun writeLegacyPackMeta(metadata: File, packFormats: List<Int>) {
    val pack = jsonMap(jsonMap(JsonSlurper().parse(metadata))["pack"])
    metadata.writeText(JsonOutput.toJson(mapOf(
            "pack" to linkedMapOf("description" to pack["description"], "pack_format" to packFormats[0],
                    "supported_formats" to packFormats)
    )), Charsets.UTF_8)
}

/** Writes the bundled-wiki index (slug + first `# ` heading per page) as the per-repo scripts did. */
fun writeWikiIndex(wikiSrcDir: File, outDir: File, included: (File) -> Boolean) {
    outDir.mkdirs()
    val entries = mutableListOf<Pair<String, String>>()
    (wikiSrcDir.listFiles() ?: emptyArray())
            .filter { it.isFile && it.name.endsWith(".md") && included(it) }
            .sortedBy { it.name }
            .forEach { f ->
                val slug = f.name.substring(0, f.name.length - 3)
                var title = slug.replace('-', ' ')
                for (line in f.readLines(Charsets.UTF_8)) {
                    val t = line.trim()
                    if (t.startsWith("# ")) {
                        title = t.substring(2).trim()
                        break
                    }
                    if (t.isNotEmpty()) {
                        break
                    }
                }
                entries += slug to title
            }
    val sb = StringBuilder("{\n  \"pages\": [\n")
    entries.forEachIndexed { i, e ->
        sb.append("    {\"slug\": ").append(JsonOutput.toJson(e.first))
                .append(", \"title\": ").append(JsonOutput.toJson(e.second)).append("}")
                .append(if (i < entries.size - 1) "," else "").append("\n")
    }
    sb.append("  ]\n}\n")
    File(outDir, "index.json").writeText(sb.toString(), Charsets.UTF_8)
}
