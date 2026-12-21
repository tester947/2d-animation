# Cartoon scene JSON contract (schema 1.0)

Every AI cartoon in Polyform is described by one JSON document. The planner writes it (today a fast rule-based interpreter; an on-device LLM later), `CartoonValidator` checks it, and `CartoonCompiler` turns it into animated 3D. The document is saved inside the project (`Scene.cartoon`), so chat edits change the plan and the scene is rebuilt from it.

Time is in **frames**. At 25 fps, frame 250 is 10 seconds.

```json
{
  "schema_version": "1.0",
  "project_id": "project_001",
  "project_name": "Farmer and Boy",
  "settings": { "fps": 25, "width": 1280, "height": 720, "duration": 30, "time_of_day": "day" },
  "assets": {
    "characters": ["farmer_001", "boy_001"],
    "objects": ["tomato_001"],
    "environment": "village_farm_001"
  },
  "timeline": [
    {
      "id": "scene_001",
      "start_frame": 0,
      "end_frame": 116,
      "actors": [
        { "asset_id": "farmer_001", "position": [-0.9, 0, 0], "rotation": [0, 0, 0],
          "animation": "wave", "expression": "happy", "look_at": "boy_001" },
        { "asset_id": "boy_001", "position": [0.9, 0, 0], "animation": "listen", "expression": "neutral",
          "walk_to": null }
      ],
      "props": [ { "asset_id": "tomato_001", "parent": "farmer_001", "position": [0, 0, 0] } ],
      "camera": { "preset": "two_shot", "target": "farmer_001" },
      "dialogue": [
        { "character": "farmer_001", "text": "Hello there, young friend!", "language": "en", "start_frame": 8 }
      ]
    }
  ]
}
```

## Allowed values

| Field | Values |
| --- | --- |
| `animation` | idle, talk, listen, walk, run, wave, point, show, jump, dance, clap, laugh, cry, think, surprise, nod, angry |
| `expression` | neutral, happy, sad, angry, surprised, curious, thinking |
| `camera.preset` | wide, medium_shot, close_up, two_shot, over_shoulder |
| `time_of_day` | day, morning, sunset, night |
| characters | farmer_001, boy_001, girl_001, mother_001, teacher_001, grandpa_001, grandma_001, shopkeeper_001, robot_001 |
| objects | tomato_001, vegetable_basket_001, carrot_001, apple_001, watering_can_001, football_001, book_001, chair_001, table_001, flower_pot_001 |
| environment | village_farm_001, city_street_001, park_001, home_room_001, beach_001 |

## Rules the validator enforces

- Only installed asset IDs; unknown ones are removed and reported.
- Unsupported animations, expressions or camera presets fall back to `idle`, `neutral`, `medium_shot`.
- Shots are sorted, back to back, and inside the video; the last shot ends on the last frame.
- Positions are clamped to ±20 m; actors in a shot must be in the cast; props held by someone must name a cast member.
- Dialogue start frames are kept inside their shot; text is capped at 240 characters.

`walk_to` makes the actor walk (or run, with `"animation": "run"`) from `position` to that point during the shot. `parent` makes a prop follow that character's right hand. When a line is spoken, the speaker's mouth is lip-synced to the text (and re-timed to the recorded voice at export), listeners turn their heads toward the speaker.
