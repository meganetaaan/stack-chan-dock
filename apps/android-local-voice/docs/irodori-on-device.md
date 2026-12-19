# Android端末内のIrodori

「Irodori（端末内）」はDeNAのIrodori-TTS v5 Small PDD 2stepをAndroidのCPUで動かします。合成にネット接続や別PCは使いません。「Irodori（NucBox）」は別の選択肢です。既定の声は変わりません。

## ビルド

1. [irodori-cpu v0.2.0](https://github.com/nyosegawa/irodori-cpu/releases/tag/v0.2.0) を開発環境に取得します。Android NDK 30.0.16248370とCMake、Ninjaを用意します。
2. LinuxまたはWSLで `bash native/irodori/build-android-worker.sh /path/to/irodori-cpu /path/to/ndk /path/to/output` を実行します。チェックアウトのタグを照合し、Android向けに通信機能を除いたワーカーをビルドします。
3. 出力した `libirodori_worker.so` を `app/src/main/jniLibs/arm64-v8a/` に置きます。出力した2つのNDK通知も `app/src/main/assets/irodori/NDK-NOTICE.txt` と `NDK-NOTICE.toolchain.txt` にそれぞれコピーしてからビルドします。バイナリはリポジトリに含めません。

## モデルを取り込む

1. [固定したQ8_0 GGUF](https://huggingface.co/sakasegawa/Irodori-TTS-v5-Small-PDD-2step-GGUF/tree/e74afc94f947742e59ffbbcd85f5ce6c851b72a5) の `Irodori-TTS-1.3B-PDD-2step-v5-Q8_0.gguf`（約1.76 GB）をスマホに用意します。
2. Android Dockの「ｽﾀｯｸﾁｬﾝの声」で「Irodori（端末内）」を選び、モデルを取り込みます。取り込み時にサイズとSHA-256を照合します。元のダウンロードとアプリ内コピーを同時に置くため、最初は約3.6 GBの空きが必要です。
3. 試聴してから、通常どおり会話を開始します。モデルの読み込みは最初に1回行い、アプリ内ではワーカーを再利用します。読み上げを途中で止めた場合は古い音を流さず、次の発話でワーカーを読み直します。

端末内モデルはAPKに含めません。モデルの権利は [DeNAのモデルカード](https://huggingface.co/dena-ai/Irodori-TTS-v5-Small-PDD-2step) と変換側の配布ページを参照してください。アプリに含める `dock.voice.gguf` は実在する人の録音でなく、同じPDD2でシード38と「落ち着いた日本語の声。会話らしく、はっきり話す。」を指定して生成した「午後は晴れそうです。少し散歩に出かけませんか？」を `irodori-cpu voice --model irodori-tts-v5-pdd2` で登録したものです。
