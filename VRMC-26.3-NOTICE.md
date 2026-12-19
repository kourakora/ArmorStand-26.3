# ArmorStand 26.3 port (modified version) / ArmorStand 26.3 版（改造版）について

This repository is a modified copy of TouchController
(https://github.com/TouchController/TouchController) by fifth_light and contributors.
The ArmorStand and BlazeRod modules were changed so that ArmorStand runs on Minecraft 26.3 (Fabric).
This is not an official release. Please do not report problems with this version to the original authors.

- Original work: TouchController / ArmorStand / BlazeRod, by fifth_light and contributors
- License: LGPL-3.0-or-later, the same as the original (see `LICENSE`)
- Based on upstream commit `0e5a6b1411507533417e7019bd8f9885508e1ff7` (2026-12-09)
- Modified: 2026-12-09 to 2026-12-19. Every change is a commit after the base commit
  (most of them start with `[VRMC]`).

## What was changed

- Build: point ArmorStand and BlazeRod at Minecraft 26.3 and Java 25
- Port to the 26.3 names and APIs (renderpearl, Identifier, GpuFormat, SubmitNodeCollector,
  screens, key mappings, player rendering, model camera)
- Draw the model on the public 26.3 rendering API: the CPU path, and the GPU path
  (vertex shader skinning and morphing)
- Fixes carried over from our 1.21.8 build: PMX IK target bone, held item alignment,
  itemActive animation file names, custom and itemActive animations, merging animation sets
- First person: show your own model (arms and held items) in first person, keep the head under the camera,
  and while drawing a bow or crossbow, turn the model to the view direction
- Held item models: draw a glTF model from `models/items/<namespace>/<path>.glb` in place of the held item
- `vrmc-kyudo-bow/`: a kyudo-style 3D bow resource pack and bow animations (made for this version)

Models are not included. Each player places their own model files in the game's `models` folder.

---

## 日本語

このリポジトリは、fifth_light さんたちの TouchController
（https://github.com/TouchController/TouchController）の写しに手を加えたものです。
ArmorStand と BlazeRod を、Minecraft 26.3（Fabric）で動くように直しました。
公式の版ではありません。この版で困ったことは、元の作者さんには送らないでください。

- 元の作品：TouchController / ArmorStand / BlazeRod（fifth_light さんたち）
- ライセンス：LGPL-3.0-or-later（元と同じ。`LICENSE` を見てください）
- 元にしたところ：upstream のコミット `0e5a6b14`（2026-12-09）
- 変えた日：2026-12-09〜2026-12-19。変えたことは、すべてこのコミットより後のコミットです（ほとんどが `[VRMC]` ではじまる）

### 変えたこと

- 組み立て：ArmorStand と BlazeRod を Minecraft 26.3・Java 25 向けに
- 26.3 の名前としくみに合わせた（renderpearl・Identifier・GpuFormat・SubmitNodeCollector・画面・キー・プレイヤーの描き方・モデルのカメラ）
- キャラの描き方を 26.3 の公開のしくみで作りなおした（CPU の道と、頂点シェーダーで骨をかける GPU の道）
- 1.21.8 の版で直したことを持ってきた（PMX の IK・手に持つ物の向き・itemActive のファイル名・モーションの読みこみ・モーションの組み合わせ）
- 一人称：自分のキャラ（腕と持ち物）を一人称で見せる。頭をカメラの下に置く。弓・クロスボウを引く間はキャラを視点の向きに向ける
- 持ち物の3Dモデル：`models/items/<名前空間>/<名前>.glb` があれば、手の持ち物の代わりに描く
- `vrmc-kyudo-bow/`：弓道の形の立体の弓のリソースパックと、弓を引くモーション（この版のために作った）

モデルは入っていません。各自でゲームフォルダの `models` フォルダに置きます。
