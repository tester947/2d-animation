package com.polyform.studio.editor

enum class EditorMode(val label: String) { OBJECT("Object"), EDIT("Edit"), SCULPT("Sculpt") }
enum class Tool(val label: String) { SELECT("Select"), MOVE("Move"), ROTATE("Rotate"), SCALE("Scale") }
enum class Axis(val label: String) { FREE("Free"), X("X"), Y("Y"), Z("Z") }
enum class EditSelect { VERTEX, FACE }
enum class Panel(val label: String) { NONE(""), ADD("Add"), OUTLINER("Scene"), OBJECT("Object"), MATERIAL("Material"), WORLD("World"), ANIMATE("Animate"), AI("AI"), SCULPT("Brush"), EDIT("Mesh") }

data class AiMessage(val fromUser: Boolean, val text: String)

data class EditorUi(
    val loading: Boolean = true,
    val projectName: String = "",
    val mode: EditorMode = EditorMode.OBJECT,
    val tool: Tool = Tool.SELECT,
    val axis: Axis = Axis.FREE,
    val snap: Boolean = false,
    val selectedId: String? = null,
    val panel: Panel = Panel.NONE,
    val frame: Int = 0,
    val playing: Boolean = false,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val brush: BrushSettings = BrushSettings(),
    val editSelect: EditSelect = EditSelect.VERTEX,
    val editSelectionCount: Int = 0,
    val lookThrough: Boolean = false,
    val saving: Boolean = false,
    val dirty: Boolean = false,
    val busy: String? = null,
    val aiLog: List<AiMessage> = listOf(AiMessage(false, "Hi! I run fully offline. Try \"create a red sports bike\" or \"add 3 gold spheres\".")),
    val vertexCount: Int = 0,
    val triangleCount: Int = 0,
)
