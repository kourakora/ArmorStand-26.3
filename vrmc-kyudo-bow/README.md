# 弓道の弓（VRMC）

ArmorStand のキャラが、弓を**弓道の形**で引くためのリソースパックとモーションです。
左手（弓手）で弓を持ち、右手（馬手）で矢を右ほおの横まで引きます。立体の弓は、引いている間だけ出ます。

Kyudo-style bow for ArmorStand: a resource pack with a 3D bow and the bow-drawing animations.

## 中身

| フォルダ | 何 | 入れる場所 |
|---|---|---|
| `resourcepack/vrmc-bow/` | 立体の弓のリソースパック。引いている間の弓を 8 段で描く。アイテム欄・ArmorStand なしの手・地面の弓は元の弓のまま | ゲームフォルダの `resourcepacks`（オプション → リソースパックで有効にする） |
| `animations/` | 弓を引くモーション（`_Right_` は右手に弓、`_Left_` は左手に弓） | ゲームフォルダの `models/animations` |

リリースには、この2つを zip にしたものも付けています。

## 要るもの

- Minecraft 26.3 ＋ Fabric
- ArmorStand 26.3-07d 以降（このリポジトリのリリース）。07d で、一人称でキャラの腕と弓が見え、引いている間は体が視点の向きを向く
- リソースパックの形式は 97（26.3）

## 知っておくこと

- モーションは胡桃のモデル（MMD の標準のボーン名）に合わせて作りました。ほかのモデルでも動きますが、手と弓の位置が少しずれることがあります
- 何もしていない時は弓が見えません（引く時だけ出ます）
- モーションとリソースパックはマルチで同期しません。相手の画面で弓道の形に見えるのは、相手も同じモーションとリソースパックを入れているときです
- このリソースパックは ArmorStand のキャラの手に合わせてあります。ArmorStand なしのふつうのプレイヤーで引くと、弓の向きがずれて見えます
- サーバーのリソースパック（`server.properties` の `resource-pack`）にする時は、zip のダウンロード URL と SHA-1 が要ります。リポジトリが Private のあいだは、GitHub のリリースの URL はサインインが要るので使えません

このフォルダのリソースパックとモーションは kourakora が作りました。ライセンスは [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/deed.ja)（作者名 kourakora を書けば、改変・再配布してよい）です。

The resource pack and animations in this folder were made by kourakora and are licensed under CC BY 4.0.
