# Android DockでGemmaに音声を逐次入力する

Gemmaを組み込んだデバッグ版では、スマホの中で llama.cpp b13435 が動きます。APKを入れた後は、モデルの準備や再起動のたびにADBを使う必要はありません。通常のデバッグ版やリリース版には、この実験機能は表示されません。

1. **設定 → 押して話すときの音声認識**で、**Gemmaの逐次入力を使う**を選びます。
2. 初回だけ、**モデルを準備してGemmaを起動**を押します。約3.4 GBを取得するので、Wi-Fiと十分な空き容量が必要です。途中で中断した場合は再開できます。アプリはSHA-256を検証してから読み込み、既存のLiteRTやVoskのデータは置き換えません。[配布元のモデルカードとライセンス](https://huggingface.co/ggml-org/gemma-4-E2B-it-GGUF/tree/2a8538c2e2d4687953a86c422c7c623cfd022880)も参照してください。
3. **準備完了**が出たら、押して話します。アプリを開くと、再起動後も選んだ方式が立ち上がります。アプリを閉じたり別のアプリに切り替えたりすると停止します。Voskに戻すには **Vosk を使う**を選びます。エラー時に勝手に方式を変えることはありません。

Gemmaの逐次入力は押して話す場合だけに使います。自動会話・読み上げ音声・スマホ／USBの出力先は変わりません。音声はスマホの外に送らず、MCPツールや過去の会話履歴も使いません。アプリと実行プロセスは毎回新しい認証キーで端末内だけをつなぎます。この認証はAndroidプロセス自体の身元の保証ではありません。

## デバッグAPKをビルドする

固定版の `llama-b13435-bin-android-arm64-snapdragon.tar.gz`、Node.js、tar、Android NDKのclangを使います。スクリプトがアーカイブのハッシュとネイティブファイルを検証し、実行プロセスの終了を管理する小さなプログラムをビルドします。llama.cppのMITライセンスをAPKに添付し、モデルやメーカーのGPUドライバーは同梱しません。

```sh
node scripts/stage-gemma-runtime.mjs /path/to/llama-b13435-bin-android-arm64-snapdragon.tar.gz \
  /path/to/new-generated-dir /path/to/ndk/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android28-clang
./gradlew -PcausalGemmaRuntimeDir=/path/to/new-generated-dir :app:assembleDebug
python3 scripts/test_gemma_supervisor.py
```

配布前に、対象のスマホでアプリの権限からOpenCLが使えること、再起動後にアプリを開くだけで最初の発話ができること、Voskに戻ることを確認します。スマホとUSBの出音は別々に確認します。

## Previous external-runtime benchmark (instrumentation only)
<!-- 同じ合成音声で測る -->

端末のデバッグ用保存先 `files/ptt-gemma-fixtures` に正規化済みの合成WAVを置き、手動で1本または全8本を流します。実際のマイクは使いません。以下の `-e pttMode` を `vosk` に変えて同じ音声を比較できます。計測の出口は両方ともPiperとAndroidの再生キューです。

```sh
adb shell am instrument --user 10 -w \
  -e class 'jp.stackchan.localvoicepoc.conversation.CausalAudioDevicePilotTest#replayFixtureThroughCausalOrVoskPtt' \
  -e causalAudioPilot true -e pttMode gemma -e fixture digits \
  jp.stackchan.localvoicepoc.gemmapilot/androidx.test.runner.AndroidJUnitRunner
```

`fixture` には `digits`、`name` など、または `all` を指定できます。ログの `DockGemmaCausalPilot` から、入力終了、最初の返答、合成と再生キューまでの差を取り出せます。音量設定には触れません。再生キューの時刻と、スピーカーから実際に聞こえた時刻は別です。
