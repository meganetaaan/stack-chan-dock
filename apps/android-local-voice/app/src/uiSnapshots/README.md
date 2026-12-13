# 会話画面の比較

[ビルド用の依存物](../../libs/README.md)を準備してから、`apps/android-local-voice` で実行します。初回は Robolectric の Android ランタイムをダウンロードします。

```sh
./scripts/dev.sh ./gradlew -PuiSnapshots :app:testDebugUnitTest --tests '*StackChanSnapshotTest'
```

`app/build/reports/uiSnapshots/testDebugUnitTest/` に 390 × 844 dp、同じ場所の `compact/` に 320 × 568 dp の PNG を出力します。いずれも Android 15、日本語、xhdpi です。変更の前後で同じテストを実行し、同名の画像を並べて確認します。

- `setup`、`voice`、`device` で初回準備の案内と操作を確認します。
- `disconnected`、`permission` で切断時とマイク権限の拒否後にとれる操作を確認します。
- `phone`、`large-type`（文字倍率 1.5）、`listening`（ダークテーマ）、`conversation` で文字の欠け、状態の伝わり方、操作のしやすさを比較します。
- `settings` は会話画面の設定ボタンを押した直後です。

Robolectric のネイティブ描画で、固定の状態を渡した `StackChanScreen` を撮影します。設定ボタンが表示され、画像が単色でないことを自動検査します。レイアウトと文言は目視で評価します。実機の権限ダイアログ、USB 接続、音声、モデル読み込みは別途実機で確認してください。
