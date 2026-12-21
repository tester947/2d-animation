package com.polyform.studio.ai.cartoon

import com.polyform.studio.core.math.Vec3
import com.polyform.studio.core.mesh.PrimitiveType
import com.polyform.studio.core.mesh.PrimitiveType.*
import com.polyform.studio.core.scene.SceneObject
import com.polyform.studio.editor.SceneBuilder

enum class AssetCategory(val label: String) { CHARACTER("Characters"), OBJECT("Objects"), ENVIRONMENT("Backgrounds") }

/** One entry of the asset library (the same metadata a downloadable pack's manifest.json carries). */
data class AssetInfo(
    val id: String,
    val name: String,
    val category: AssetCategory,
    val tags: List<String>,
    val description: String,
)

enum class Age { CHILD, ADULT, ELDER, ROBOT }
enum class Look { STRAW_HAT, SPIKY_HAIR, PIGTAILS, LONG_HAIR, GLASSES, BEARD, BUN, APRON, ROBOT }

/** An original stylized character built on the shared humanoid rig. */
data class CharacterDef(
    val info: AssetInfo,
    val age: Age,
    val scale: Float,
    val headD: Float,
    val skin: Int,
    val hair: Int,
    val shirt: Int,
    val pants: Int,
    val shoes: Int,
    val looks: Set<Look>,
    val voicePitch: Float,
    val voiceRate: Float,
    val iris: Int = 0xFF5B3A1E.toInt(),
    val mustache: Boolean = false,
) {
    val id get() = info.id
    val name get() = info.name
    /** Top of the head in world units at this character's scale. */
    val height get() = (CartoonRig.NECK_Y + headD * 1.02f) * scale
    val eyeHeight get() = (CartoonRig.NECK_Y + headD * 0.52f) * scale
}

data class ObjectDef(val info: AssetInfo, val size: Float, val build: (SceneBuilder, SceneObject) -> Unit) {
    val id get() = info.id
}

data class EnvironmentDef(val info: AssetInfo, val build: (SceneBuilder, Boolean) -> Unit) {
    val id get() = info.id
}

/** Parts of a built character that the animation baker drives. */
class CartoonRig(
    val def: CharacterDef,
    val root: SceneObject,
    val head: SceneObject,
    val armL: SceneObject, val armR: SceneObject,
    val legL: SceneObject, val legR: SceneObject,
    val hand: SceneObject,
    val eyes: List<SceneObject>,
    val browL: SceneObject, val browR: SceneObject,
    val mouth: SceneObject,
    val cheeks: List<SceneObject>,
) {
    companion object { const val NECK_Y = 1.58f }
}

/**
 * The built-in asset library: original cartoon characters, props and backgrounds made from the
 * app's own procedural shapes. It is the "installed pack" the planner may choose from; the AI
 * can only use IDs listed here.
 */
object CartoonLibrary {
    private fun c(v: Long) = v.toInt()

    val characters: List<CharacterDef> = listOf(
        CharacterDef(AssetInfo("farmer_001", "Farmer", AssetCategory.CHARACTER, listOf("farmer", "villager", "uncle", "gardener", "man", "father", "dad"), "Friendly farmer with a straw hat"),
            Age.ADULT, 0.8f, 0.68f, c(0xFFE0A77E), c(0xFF4A3426), c(0xFF4E8F3A), c(0xFF35609C), c(0xFF5A3A22), setOf(Look.STRAW_HAT), 0.82f, 0.95f, mustache = true),
        CharacterDef(AssetInfo("boy_001", "Boy", AssetCategory.CHARACTER, listOf("boy", "kid", "child", "son", "student", "brother"), "Curious boy with spiky hair"),
            Age.CHILD, 0.52f, 0.86f, c(0xFFF0C29E), c(0xFF2B1D14), c(0xFFE5533D), c(0xFF2F4A7A), c(0xFFF2F2F2), setOf(Look.SPIKY_HAIR), 1.45f, 1.05f),
        CharacterDef(AssetInfo("girl_001", "Girl", AssetCategory.CHARACTER, listOf("girl", "daughter", "sister", "little girl"), "Cheerful girl with pigtails"),
            Age.CHILD, 0.5f, 0.86f, c(0xFFC98E68), c(0xFF1F1410), c(0xFFF06FA8), c(0xFF7B4FBF), c(0xFFF06FA8), setOf(Look.PIGTAILS), 1.6f, 1.05f, iris = c(0xFF2E1B10)),
        CharacterDef(AssetInfo("mother_001", "Mother", AssetCategory.CHARACTER, listOf("mother", "mom", "mum", "woman", "lady", "aunt", "wife"), "Kind mother with long hair"),
            Age.ADULT, 0.76f, 0.66f, c(0xFFB97C57), c(0xFF22150F), c(0xFFF2A93B), c(0xFF8A3F5E), c(0xFF6B2E44), setOf(Look.LONG_HAIR), 1.2f, 1f),
        CharacterDef(AssetInfo("teacher_001", "Teacher", AssetCategory.CHARACTER, listOf("teacher", "sir", "professor", "doctor", "mr"), "Teacher with glasses"),
            Age.ADULT, 0.8f, 0.66f, c(0xFF8C5A3C), c(0xFF151010), c(0xFF5C7FB8), c(0xFF3A3D44), c(0xFF222222), setOf(Look.GLASSES), 0.95f, 0.98f),
        CharacterDef(AssetInfo("grandpa_001", "Grandpa", AssetCategory.CHARACTER, listOf("grandpa", "grandfather", "old man", "grandad", "elder"), "Grandpa with a white beard"),
            Age.ELDER, 0.74f, 0.68f, c(0xFFE3B08C), c(0xFFE8E8E8), c(0xFF9C6B3E), c(0xFF5A5148), c(0xFF3B2A1E), setOf(Look.BEARD, Look.GLASSES), 0.75f, 0.88f),
        CharacterDef(AssetInfo("grandma_001", "Grandma", AssetCategory.CHARACTER, listOf("grandma", "grandmother", "old woman", "granny"), "Grandma with a hair bun"),
            Age.ELDER, 0.7f, 0.68f, c(0xFFD9A07A), c(0xFFDADADA), c(0xFF8E5FA8), c(0xFF6B5B7A), c(0xFF4A3A55), setOf(Look.BUN, Look.GLASSES), 1.05f, 0.88f),
        CharacterDef(AssetInfo("shopkeeper_001", "Shopkeeper", AssetCategory.CHARACTER, listOf("shopkeeper", "seller", "vendor", "shop owner", "cook", "chef"), "Shopkeeper wearing an apron"),
            Age.ADULT, 0.8f, 0.7f, c(0xFFA8714F), c(0xFF2A1C12), c(0xFFD84B4B), c(0xFF2B2D33), c(0xFF222222), setOf(Look.APRON), 0.9f, 1f, mustache = true),
        CharacterDef(AssetInfo("robot_001", "Robot", AssetCategory.CHARACTER, listOf("robot", "android", "bot"), "Helpful little robot"),
            Age.ROBOT, 0.62f, 0.74f, c(0xFFB0B8C4), c(0xFF7C5CFF), c(0xFF8C96A6), c(0xFF5D6675), c(0xFF3D4452), setOf(Look.ROBOT), 1.3f, 1f, iris = c(0xFF3DD6FF)),
    )

    val objects: List<ObjectDef> = listOf(
        ObjectDef(AssetInfo("tomato_001", "Red tomato", AssetCategory.OBJECT, listOf("tomato", "tomatoes", "food", "red", "vegetable", "farm"), "A shiny red tomato"), 0.16f) { b, g ->
            b.part("Tomato", SPHERE, Vec3(0f, 0.08f, 0f), Vec3(0.17f, 0.14f, 0.17f), color = c(0xFFE0301E), roughness = 0.25f, parent = g)
            b.part("Tomato leaves", CONE, Vec3(0f, 0.16f, 0f), Vec3(0.09f, 0.03f, 0.09f), Vec3(180f, 0f, 0f), c(0xFF3E8E41), parent = g)
            b.part("Tomato stem", CYLINDER, Vec3(0f, 0.18f, 0f), Vec3(0.015f, 0.04f, 0.015f), color = c(0xFF2F6B2F), parent = g)
        },
        ObjectDef(AssetInfo("vegetable_basket_001", "Vegetable basket", AssetCategory.OBJECT, listOf("basket", "vegetables", "vegetable basket", "harvest"), "Woven basket full of vegetables"), 0.6f) { b, g ->
            b.part("Basket", CYLINDER, Vec3(0f, 0.14f, 0f), Vec3(0.55f, 0.28f, 0.55f), color = c(0xFFB07A3F), roughness = 0.95f, parent = g)
            b.part("Basket rim", TORUS, Vec3(0f, 0.28f, 0f), Vec3(0.56f, 0.4f, 0.56f), color = c(0xFF8B5A2B), roughness = 0.9f, parent = g)
            b.part("Basket handle", TORUS, Vec3(0f, 0.32f, 0f), Vec3(0.45f, 0.45f, 0.45f), Vec3(90f, 0f, 0f), c(0xFF8B5A2B), parent = g)
            listOf(Vec3(0.1f, 0.3f, 0.08f) to c(0xFFE0301E), Vec3(-0.12f, 0.3f, 0f) to c(0xFFE0301E), Vec3(0f, 0.31f, -0.12f) to c(0xFF7CB342), Vec3(0.02f, 0.33f, 0.12f) to c(0xFFF57C00))
                .forEach { (p, col) -> b.part("Vegetable", SPHERE, p, Vec3.ONE * 0.15f, color = col, roughness = 0.3f, parent = g) }
        },
        ObjectDef(AssetInfo("carrot_001", "Carrot", AssetCategory.OBJECT, listOf("carrot", "carrots", "vegetable", "orange", "food"), "Crunchy orange carrot"), 0.25f) { b, g ->
            b.part("Carrot", CONE, Vec3(0f, 0.12f, 0f), Vec3(0.07f, 0.24f, 0.07f), Vec3(180f, 0f, 0f), c(0xFFF57C00), roughness = 0.5f, parent = g)
            b.part("Carrot leaves", CONE, Vec3(0f, 0.28f, 0f), Vec3(0.06f, 0.1f, 0.06f), color = c(0xFF43A047), parent = g)
        },
        ObjectDef(AssetInfo("apple_001", "Apple", AssetCategory.OBJECT, listOf("apple", "apples", "fruit", "food"), "Juicy red apple"), 0.14f) { b, g ->
            b.part("Apple", SPHERE, Vec3(0f, 0.07f, 0f), Vec3(0.14f, 0.13f, 0.14f), color = c(0xFFC62828), roughness = 0.3f, parent = g)
            b.part("Apple stem", CYLINDER, Vec3(0f, 0.15f, 0f), Vec3(0.012f, 0.05f, 0.012f), color = c(0xFF5D4037), parent = g)
            b.part("Apple leaf", SPHERE, Vec3(0.03f, 0.16f, 0f), Vec3(0.05f, 0.012f, 0.025f), color = c(0xFF43A047), parent = g)
        },
        ObjectDef(AssetInfo("watering_can_001", "Watering can", AssetCategory.OBJECT, listOf("watering can", "watering", "garden"), "Green watering can"), 0.4f) { b, g ->
            b.part("Can body", CYLINDER, Vec3(0f, 0.15f, 0f), Vec3(0.26f, 0.3f, 0.26f), color = c(0xFF2E9D5B), metallic = 0.4f, roughness = 0.35f, parent = g)
            b.part("Can spout", CYLINDER, Vec3(0.2f, 0.22f, 0f), Vec3(0.04f, 0.3f, 0.04f), Vec3(0f, 0f, -55f), c(0xFF2E9D5B), 0.4f, 0.35f, parent = g)
            b.part("Can handle", TORUS, Vec3(-0.05f, 0.3f, 0f), Vec3(0.2f, 0.3f, 0.2f), Vec3(90f, 0f, 0f), c(0xFF247A47), parent = g)
        },
        ObjectDef(AssetInfo("football_001", "Football", AssetCategory.OBJECT, listOf("ball", "football", "soccer ball", "toy"), "Black and white football"), 0.22f) { b, g ->
            b.part("Ball", ICOSPHERE, Vec3(0f, 0.11f, 0f), Vec3.ONE * 0.22f, color = c(0xFFF5F5F5), roughness = 0.4f, smooth = false, parent = g)
            b.part("Ball patch", SPHERE, Vec3(0f, 0.2f, 0f), Vec3(0.08f, 0.04f, 0.08f), color = c(0xFF212121), parent = g)
            b.part("Ball patch", SPHERE, Vec3(0.09f, 0.1f, 0.03f), Vec3(0.04f, 0.08f, 0.08f), color = c(0xFF212121), parent = g)
        },
        ObjectDef(AssetInfo("book_001", "Book", AssetCategory.OBJECT, listOf("book", "story book", "notebook", "school"), "Blue story book"), 0.25f) { b, g ->
            b.part("Book cover", CUBE, Vec3(0f, 0.025f, 0f), Vec3(0.22f, 0.05f, 0.3f), color = c(0xFF1E5AA8), roughness = 0.6f, parent = g)
            b.part("Book pages", CUBE, Vec3(0.008f, 0.025f, 0f), Vec3(0.2f, 0.04f, 0.285f), color = c(0xFFF7F1E1), roughness = 0.9f, parent = g)
        },
        ObjectDef(AssetInfo("chair_001", "Wooden chair", AssetCategory.OBJECT, listOf("chair", "seat", "stool", "furniture"), "Simple wooden chair"), 0.9f) { b, g ->
            val wood = c(0xFF8B5A2B)
            b.part("Seat", CUBE, Vec3(0f, 0.45f, 0f), Vec3(0.45f, 0.05f, 0.45f), color = wood, parent = g)
            b.part("Back", CUBE, Vec3(0f, 0.72f, -0.2f), Vec3(0.45f, 0.5f, 0.05f), color = wood, parent = g)
            for (x in listOf(-0.19f, 0.19f)) for (z in listOf(-0.19f, 0.19f)) b.part("Leg", CUBE, Vec3(x, 0.22f, z), Vec3(0.05f, 0.45f, 0.05f), color = wood, parent = g)
        },
        ObjectDef(AssetInfo("table_001", "Wooden table", AssetCategory.OBJECT, listOf("table", "desk", "furniture"), "Small wooden table"), 1.1f) { b, g ->
            val wood = c(0xFFA0703F)
            b.part("Table top", CUBE, Vec3(0f, 0.74f, 0f), Vec3(1.1f, 0.06f, 0.7f), color = wood, parent = g)
            for (x in listOf(-0.48f, 0.48f)) for (z in listOf(-0.28f, 0.28f)) b.part("Table leg", CUBE, Vec3(x, 0.36f, z), Vec3(0.06f, 0.72f, 0.06f), color = wood, parent = g)
        },
        ObjectDef(AssetInfo("flower_pot_001", "Flower pot", AssetCategory.OBJECT, listOf("flower", "flowers", "pot", "plant", "flower pot"), "Pot of bright flowers"), 0.5f) { b, g ->
            b.part("Pot", CYLINDER, Vec3(0f, 0.13f, 0f), Vec3(0.3f, 0.26f, 0.3f), color = c(0xFFC0623A), roughness = 0.9f, parent = g)
            b.part("Soil", CYLINDER, Vec3(0f, 0.26f, 0f), Vec3(0.27f, 0.02f, 0.27f), color = c(0xFF4E342E), parent = g)
            b.part("Stem", CYLINDER, Vec3(0f, 0.4f, 0f), Vec3(0.02f, 0.28f, 0.02f), color = c(0xFF388E3C), parent = g)
            listOf(Vec3(0f, 0.56f, 0f) to c(0xFFFFD54F), Vec3(0.09f, 0.48f, 0.02f) to c(0xFFE91E63), Vec3(-0.09f, 0.5f, -0.02f) to c(0xFF9C27B0))
                .forEach { (p, col) -> b.part("Flower", SPHERE, p, Vec3(0.11f, 0.05f, 0.11f), color = col, parent = g) }
        },
    )

    val environments: List<EnvironmentDef> = listOf(
        EnvironmentDef(AssetInfo("village_farm_001", "Village farm", AssetCategory.ENVIRONMENT, listOf("village", "farm", "field", "garden", "countryside", "crops", "farmhouse"), "Farm with crops, a barn and trees")) { b, night -> CartoonSets.village(b, night) },
        EnvironmentDef(AssetInfo("city_street_001", "City street", AssetCategory.ENVIRONMENT, listOf("city", "street", "road", "town", "market", "shop", "downtown"), "Street with buildings and lamps")) { b, night -> CartoonSets.city(b, night) },
        EnvironmentDef(AssetInfo("park_001", "Park", AssetCategory.ENVIRONMENT, listOf("park", "playground", "forest", "picnic", "outside"), "Green park with trees and a bench")) { b, night -> CartoonSets.park(b, night) },
        EnvironmentDef(AssetInfo("home_room_001", "Home room", AssetCategory.ENVIRONMENT, listOf("home", "house", "room", "kitchen", "inside", "indoors", "classroom", "school", "class"), "Cosy room with a window and shelves")) { b, night -> CartoonSets.room(b, night) },
        EnvironmentDef(AssetInfo("beach_001", "Beach", AssetCategory.ENVIRONMENT, listOf("beach", "sea", "ocean", "sand", "shore"), "Sunny beach with palm trees")) { b, night -> CartoonSets.beach(b, night) },
    )

    fun character(id: String) = characters.firstOrNull { it.id == id }
    fun obj(id: String) = objects.firstOrNull { it.id == id }
    fun environment(id: String) = environments.firstOrNull { it.id == id }
    fun isKnown(id: String) = character(id) != null || obj(id) != null || environment(id) != null

    val all: List<AssetInfo> get() = characters.map { it.info } + objects.map { it.info } + environments.map { it.info }

    /** Search by name, tag, category or ID (the asset browser and the planner both use this). */
    fun search(query: String, category: AssetCategory? = null): List<AssetInfo> {
        val q = query.trim().lowercase()
        return all.filter { category == null || it.category == category }.filter {
            q.isEmpty() || it.id.contains(q) || it.name.lowercase().contains(q) || it.tags.any { t -> t.contains(q) || q.contains(t) } || it.category.label.lowercase().contains(q)
        }
    }

    // ------------------------------------------------------------------ character builder

    fun buildCharacter(b: SceneBuilder, def: CharacterDef, displayName: String = def.name): CartoonRig {
        val root = b.group(displayName)
        val robot = Look.ROBOT in def.looks
        val metal = if (robot) 0.7f else 0f
        val d = def.headD
        val neck = CartoonRig.NECK_Y
        val child = def.age == Age.CHILD
        val legLen = if (child) 0.72f else 0.8f
        val hipY = legLen + 0.06f
        // Torso
        b.part("$displayName body", if (robot) CUBE else CAPSULE, Vec3(0f, (hipY + neck) / 2f, 0f),
            if (robot) Vec3(0.6f, neck - hipY + 0.05f, 0.38f) else Vec3(if (child) 0.62f else 0.72f, neck - hipY + 0.32f, 0.46f),
            color = def.shirt, metallic = metal, roughness = 0.65f, parent = root)
        if (Look.APRON in def.looks) b.part("$displayName apron", CUBE, Vec3(0f, hipY + 0.2f, 0.2f), Vec3(0.5f, 0.62f, 0.04f), color = 0xFFF5F5F5.toInt(), roughness = 0.8f, parent = root)
        if (def.age == Age.ADULT && Look.STRAW_HAT in def.looks) {
            // Overall straps
            for (s in listOf(-1f, 1f)) b.part("$displayName strap", CUBE, Vec3(s * 0.15f, neck - 0.22f, 0.21f), Vec3(0.07f, 0.42f, 0.04f), color = def.pants, parent = root)
            b.part("$displayName bib", CUBE, Vec3(0f, hipY + 0.16f, 0.2f), Vec3(0.42f, 0.34f, 0.05f), color = def.pants, parent = root)
        }
        // Head
        val head = b.group("$displayName head").also { b.reparent(it, root); b.moveTo(it, Vec3(0f, neck, 0f)) }
        val faceC = Vec3(0f, d * 0.48f, 0f)
        b.part("$displayName face", if (robot) CUBE else SPHERE, faceC, if (robot) Vec3(d * 0.95f, d * 0.82f, d * 0.85f) else Vec3(d, d * 0.96f, d * 0.94f),
            color = def.skin, metallic = metal, roughness = 0.55f, parent = head)
        if (!robot) {
            b.part("$displayName nose", SPHERE, faceC + Vec3(0f, -d * 0.04f, d * 0.47f), Vec3(d * 0.13f, d * 0.11f, d * 0.12f), color = def.skin, roughness = 0.5f, parent = head)
            for (s in listOf(-1f, 1f)) b.part("$displayName ear", SPHERE, faceC + Vec3(s * d * 0.48f, 0f, 0f), Vec3(d * 0.12f, d * 0.2f, d * 0.12f), color = def.skin, parent = head)
        } else {
            b.part("$displayName antenna", CYLINDER, faceC + Vec3(0f, d * 0.55f, 0f), Vec3(0.03f, d * 0.3f, 0.03f), color = def.pants, metallic = 0.8f, parent = head)
            b.part("$displayName antenna light", SPHERE, faceC + Vec3(0f, d * 0.72f, 0f), Vec3.ONE * 0.08f, color = def.hair, emission = 1.2f, parent = head)
        }
        // Hair and hats
        when {
            robot -> Unit
            Look.STRAW_HAT in def.looks -> {
                b.part("$displayName hair", SPHERE, faceC + Vec3(0f, d * 0.12f, -d * 0.05f), Vec3(d * 1.03f, d * 0.85f, d * 0.98f), color = def.hair, roughness = 0.8f, parent = head)
                b.part("$displayName hat brim", CYLINDER, faceC + Vec3(0f, d * 0.4f, 0f), Vec3(d * 1.75f, 0.035f, d * 1.75f), color = 0xFFE3C16F.toInt(), roughness = 0.9f, parent = head)
                b.part("$displayName hat top", CYLINDER, faceC + Vec3(0f, d * 0.55f, 0f), Vec3(d * 0.85f, d * 0.32f, d * 0.85f), color = 0xFFE3C16F.toInt(), roughness = 0.9f, parent = head)
                b.part("$displayName hat band", CYLINDER, faceC + Vec3(0f, d * 0.45f, 0f), Vec3(d * 0.87f, d * 0.08f, d * 0.87f), color = 0xFFB0413E.toInt(), parent = head)
            }
            else -> {
                b.part("$displayName hair", SPHERE, faceC + Vec3(0f, d * 0.14f, -d * 0.06f), Vec3(d * 1.05f, d * 0.82f, d * 0.98f), color = def.hair, roughness = 0.8f, parent = head)
                if (Look.SPIKY_HAIR in def.looks) for (i in -2..2) b.part("$displayName spike", CONE, faceC + Vec3(i * d * 0.15f, d * 0.5f, d * 0.12f - kotlin.math.abs(i) * 0.02f), Vec3(d * 0.2f, d * 0.26f, d * 0.2f), Vec3(-25f, 0f, -i * 14f), def.hair, parent = head)
                if (Look.PIGTAILS in def.looks) for (s in listOf(-1f, 1f)) {
                    b.part("$displayName pigtail", SPHERE, faceC + Vec3(s * d * 0.6f, d * 0.05f, -d * 0.1f), Vec3(d * 0.32f, d * 0.42f, d * 0.32f), color = def.hair, parent = head)
                    b.part("$displayName bow", SPHERE, faceC + Vec3(s * d * 0.5f, d * 0.25f, -d * 0.05f), Vec3(d * 0.14f, d * 0.1f, d * 0.1f), color = def.shirt, parent = head)
                }
                if (Look.LONG_HAIR in def.looks) b.part("$displayName long hair", CAPSULE, faceC + Vec3(0f, -d * 0.25f, -d * 0.3f), Vec3(d * 1.02f, d * 1.1f, d * 0.5f), color = def.hair, roughness = 0.8f, parent = head)
                if (Look.BUN in def.looks) b.part("$displayName bun", SPHERE, faceC + Vec3(0f, d * 0.52f, -d * 0.25f), Vec3.ONE * d * 0.38f, color = def.hair, parent = head)
            }
        }
        if (Look.BEARD in def.looks) b.part("$displayName beard", SPHERE, faceC + Vec3(0f, -d * 0.36f, d * 0.22f), Vec3(d * 0.7f, d * 0.5f, d * 0.5f), color = def.hair, roughness = 0.9f, parent = head)
        if (def.mustache) b.part("$displayName mustache", CAPSULE, faceC + Vec3(0f, -d * 0.15f, d * 0.45f), Vec3(d * 0.1f, d * 0.42f, d * 0.09f), Vec3(0f, 0f, 90f), def.hair, roughness = 0.9f, parent = head)
        // Eyes: white, iris, pupil and a highlight, grouped so a blink squashes the whole eye.
        val eyes = mutableListOf<SceneObject>()
        val eyeY = d * 0.56f; val eyeX = d * 0.19f; val eyeZ = d * 0.4f
        val eyeD = d * (if (child) 0.3f else 0.25f)
        for (s in listOf(-1f, 1f)) {
            val eg = b.group("$displayName eye").also { b.reparent(it, head); b.moveTo(it, Vec3(s * eyeX, eyeY, eyeZ)) }
            b.part("$displayName eye white", SPHERE, Vec3.ZERO, Vec3(eyeD * 0.95f, eyeD * 1.1f, eyeD * 0.6f), color = 0xFFFFFFFF.toInt(), roughness = 0.25f, emission = if (robot) 0.6f else 0f, parent = eg)
            b.part("$displayName iris", SPHERE, Vec3(0f, 0f, eyeD * 0.2f), Vec3(eyeD * 0.6f, eyeD * 0.66f, eyeD * 0.3f), color = def.iris, roughness = 0.2f, emission = if (robot) 1f else 0f, parent = eg)
            b.part("$displayName pupil", SPHERE, Vec3(0f, 0f, eyeD * 0.3f), Vec3(eyeD * 0.3f, eyeD * 0.34f, eyeD * 0.15f), color = 0xFF0E0E10.toInt(), roughness = 0.1f, parent = eg)
            b.part("$displayName eye shine", SPHERE, Vec3(eyeD * 0.12f, eyeD * 0.16f, eyeD * 0.36f), Vec3.ONE * eyeD * 0.14f, color = 0xFFFFFFFF.toInt(), emission = 1.5f, parent = eg)
            if (Look.GLASSES in def.looks) b.part("$displayName glasses", TORUS, Vec3(0f, 0f, eyeD * 0.45f), Vec3(eyeD * 1.6f, eyeD * 0.5f, eyeD * 1.6f), Vec3(90f, 0f, 0f), 0xFF2B2B2B.toInt(), metallic = 0.6f, parent = eg)
            eyes += eg
        }
        val brows = listOf(-1f, 1f).map { s ->
            b.part("$displayName brow", CAPSULE, Vec3(s * eyeX, eyeY + eyeD * 0.85f, eyeZ + d * 0.06f), Vec3(d * 0.06f, d * 0.22f, d * 0.06f), Vec3(0f, 0f, 90f), if (robot) def.hair else darker(def.hair), roughness = 0.8f, parent = head)
        }
        val mouth = b.part("$displayName mouth", SPHERE, Vec3(0f, d * 0.22f, d * 0.43f), Vec3(d * 0.24f, d * 0.05f, d * 0.08f), color = if (robot) def.hair else 0xFF7A1F2B.toInt(), roughness = 0.5f, emission = if (robot) 0.8f else 0f, parent = head)
        val cheeks = if (robot) emptyList() else listOf(-1f, 1f).map { s ->
            b.part("$displayName cheek", SPHERE, Vec3(s * d * 0.3f, d * 0.33f, d * 0.36f), Vec3(d * 0.16f, d * 0.09f, d * 0.05f), color = 0xFFF28B82.toInt(), roughness = 0.6f, parent = head)
        }
        // Limbs on pivots at the shoulders and hips.
        fun limb(label: String, at: Vec3, len: Float, thick: Float, col: Int, endPrim: PrimitiveType, endCol: Int, endSize: Vec3): SceneObject {
            val pivot = b.group("$displayName $label").also { b.reparent(it, root); b.moveTo(it, at) }
            b.part("$displayName $label part", if (robot) CYLINDER else CAPSULE, Vec3(0f, -len / 2f, 0f), Vec3(thick, len + thick * 0.3f, thick), color = col, metallic = metal, roughness = 0.65f, parent = pivot)
            b.part("$displayName $label end", endPrim, Vec3(0f, -len, if (endPrim == CUBE) 0.07f else 0f), endSize, color = endCol, metallic = metal, parent = pivot)
            return pivot
        }
        val armLen = if (child) 0.56f else 0.64f
        val shoulderX = if (child) 0.38f else 0.44f
        val handSize = Vec3.ONE * (if (child) 0.17f else 0.16f)
        val armL = limb("left arm", Vec3(shoulderX, neck - 0.12f, 0f), armLen, 0.19f, def.shirt, SPHERE, def.skin, handSize)
        val armR = limb("right arm", Vec3(-shoulderX, neck - 0.12f, 0f), armLen, 0.19f, def.shirt, SPHERE, def.skin, handSize)
        val legL = limb("left leg", Vec3(0.15f, hipY, 0f), legLen, 0.24f, def.pants, CUBE, def.shoes, Vec3(0.2f, 0.12f, 0.34f))
        val legR = limb("right leg", Vec3(-0.15f, hipY, 0f), legLen, 0.24f, def.pants, CUBE, def.shoes, Vec3(0.2f, 0.12f, 0.34f))
        // Anchor for held props, at the right hand.
        val hand = b.group("$displayName hand").also { b.reparent(it, armR); b.moveTo(it, Vec3(0f, -armLen - 0.05f, 0.08f)) }
        return CartoonRig(def, root, head, armL, armR, legL, legR, hand, eyes, brows[1], brows[0], mouth, cheeks)
    }

    private fun darker(col: Int): Int {
        val r = ((col shr 16) and 0xFF) * 6 / 10; val g = ((col shr 8) and 0xFF) * 6 / 10; val bl = (col and 0xFF) * 6 / 10
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or bl
    }

    fun buildObject(b: SceneBuilder, def: ObjectDef, name: String = def.info.name): SceneObject {
        val g = b.group(name)
        def.build(b, g)
        return g
    }
}
