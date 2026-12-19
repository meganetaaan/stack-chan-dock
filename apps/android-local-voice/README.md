# ｽﾀｯｸﾁｬﾝ Android Local Voice Dock App

Piper Plus 1.13、Piper Plus 2.0.1、VOICEVOX:ずんだもん、sanoTTS-jp、Pocket TTS日本語を設定から選べます。接続したDockとスマホ単体の会話、端末内の録音・声の作成、Pocket日本語の標準10音声に対応します。

![待機、自動会話、録音、思考、読み上げ、会話履歴の画面例](docs/conversation-states.png)

- [統合内容・ビルド前提・検証範囲](docs/ANDROID_INTEGRATION.md)
- [スマホ単体の会話](docs/PHONE_MODE.md)
- [押して話すときの日本語逐次認識](docs/PTT_VOSK.md)・[終了操作から応答までの測定](docs/PTT_LATENCY.md)
- [声の録音](docs/REFERENCE_RECORDING.md)・[保存録音の削除](docs/RECORDING_DELETION.md)
- [Pocketの準備](docs/POCKET.md)・[本人の参照音声](docs/POCKET_REFERENCE_VOICES.md)・[標準10音声](docs/POCKET_PRESETS.md)
- [Piperの再ビルド](docs/PIPER_REBUILD.md)・[Piper 2](docs/PIPER2_EVALUATION.md)・[VOICEVOX](docs/VOICEVOX.md)・[sanoTTS](docs/SANO.md)

モデル・辞書・録音・話者状態はリポジトリに同梱しません。ネイティブAAR/SOもGit管理外です。[依存物の配置](app/libs/README.md)を済ませてからビルドします。評価アプリの継続更新には `-PsanoEvaluation=true` を使います（`jp.stackchan.localvoicepoc.sanoeval`、versionCode 9）。通常ビルドは `jp.stackchan.localvoicepoc` で、別パッケージです。

Android端末をｽﾀｯｸﾁｬﾝの頭脳として、完全ローカルの日本語音声会話を動かすdock appです。

```text
M5Stack CoreS3 microphone (16 kHz PCM, USB CDC)
        ↓
WebRTC VAD (20 ms frames) + adaptive RMS
        ↓
sherpa-onnx Whisper Small multilingual（language=ja）
        ↓
LiteRT-LM / Gemma 4、またはRunAnywhere llama.cpp / Agents A1 4B
        ↓ streamed Japanese text
Piper Plus Android AAR + Japanese voice model
        ↓ PCM16（既定24 kHzへ変換）
M5Stack CoreS3 AudioOut (USB CDC)
```

Android端末をUSBホスト、M5Stack CoreS3をUSB Serial/JTAGデバイスとして接続します。
会話パイプラインの音声I/Oには`SerialPcmAudioSource`と`SerialPcmAudioSink`を使います。
USB切断時は会話を停止し、再接続後に画面から通信を再試行できます。

## 実装済み

- Gemma 4 E2B/E4BとAgents A1 4Bを切り替えるアプリ内LLM推論
- モデル選択の保存、およびモデルごとに独立した保存領域
- GPU初期化、モデル能力に応じたMTP有効化、GPU失敗時のCPU退避
- RunAnywhere SDK 0.20.10とllama.cppによるAgents A1 4B GGUF推論
- Agents A1から利用できる現在日時／バッテリー状態の端末ツール
- 選択したLLMを途中再開し、サイズとSHA-256を検証してから配置するアプリ内ダウンローダー
- RunAnywhere SDK 0.20.10によるWhisperファイル管理とONNXバックエンド登録
- sherpa-onnxを直接使い、認識器生成時に`language=ja`を固定するバッチSTT
- ランタイムに依存しない`LocalLanguageModel`境界と4ターンの短期履歴
- LiteRT-LMの会話セッションを再利用するストリーミング生成
- Gemmaのthinking無効化
- 句点単位でのPiper Plus逐次合成とCoreS3 AudioOut再生
- タップ式Push-to-Talk
- WebRTC VADの20 msフレームと適応RMS判定を使う自動発話区切り
- 350 ms未満のクリック音などを破棄し、15秒の強制打ち切りまで待たない誤検出処理
- Whisperへ渡したPCMのWAV保存と、認識結果を対応付けるJSON metadata
- 自動会話中の「発話待ち」「発話中」表示
- Whisperの非音声字幕だけで構成された認識結果の破棄
- LLMの初回ページ読み込みをモデル準備中に行うウォームアップ
- APK更新後に保存済みLLMとWhisperを再利用する処理
- 新経路の準備成功後に、旧版が保存したQwen3 4Bファイルだけを削除する移行処理
- RunAnywhere SDKをバックエンドURLのないdevelopment構成で初期化する処理
- 推論・再生の中断
- 推奨Piper Plus音声のダウンロード、SHA-256検証、辞書展開、自動ロード
- Piper音声モデル、JSON設定、OpenJTalk辞書のStorage Access Framework取込
- USB CDCの自動検出、権限取得、HELLO handshake、切断処理
- CoreS3マイクの16 kHz PCM受信とsequence欠損時の無音補完
- Piper出力を24 kHzへ逐次変換し、5秒のproducer queueとcredit制御でCoreS3へ送る処理
- 発話中の口パク、自律表情の一時停止、文単位の吹き出し表示
- CoreS3側の認識中・発話中アイコン表示
- EVENT capability交渉、頭上スワイプによる自動会話の開始・停止、拡張会話状態表示
- Piper PCM長とUSB再生終了理由を記録するJSON Lines trace
- USBシリアル向けバイナリフレームcodec、破損復帰parser、単体テスト

## 開発環境

- Linux x86_64
- `curl`、`tar`、`unzip`
- Android Studio（IDEを使う場合）
- arm64-v8a Android端末、Android 8.0以上
- USBホスト機能を持つAndroid端末とデータ通信対応USBケーブル
- USB音声対応Firmwareを書き込んだM5Stack CoreS3
- 初回モデル取得時のみインターネット接続
- Piper Plus Android AAR
- 任意音声を手動設定する場合は、Piper Plus互換の日本語`.onnx`、対応する`.json`、OpenJTalk辞書

E2Bの配布ファイルは2,588,147,712 bytes、E4Bは3,659,530,240 bytes、Agents A1 4Bは2,708,805,312 bytesです。
セットアップ開始時の空き容量は、E2BとAgents A1で3.2GiB以上、E4Bで4.0GiB以上を目安にしてください。
両モデルは別々に保存されるため、両方を取得する場合はLiteRT-LMキャッシュ、Whisper、Piper Plusを含めて7GiB以上の余裕を確保してください。

JDK 17とAndroid SDKはプロジェクト内の`.toolchains/`へ導入します。
CLIビルドのGradleキャッシュも`.gradle-user-home/`へ分離するため、システム側のJavaやAndroid SDKを変更しません。

```bash
./scripts/bootstrap-dev.sh
./scripts/dev.sh java -version
```

セットアップスクリプトはTemurin 17.0.19+10、Android Command-line Tools 14742923、Android SDK 37.0、Build Tools 35.0.0を固定して導入します。
Android Studioから開く場合は、Gradle JDKに`.toolchains/temurin-17`を指定してください。

## 1. Piper Plus AARを用意する

`app/libs/piper-plus-release.aar`は再配布条件とサイズを考慮してGit管理していません。
[Piper Plus v1.13.0](https://github.com/ayutaz/piper-plus/releases/tag/v1.13.0)のソースと同リリースworkflowのarm64-v8a成果物からAARをローカルビルドし、次のインストールスクリプトで配置してください。

```bash
./scripts/install_piper_aar.sh \
  /path/to/piper-plus/android/piper-plus/build/outputs/aar/piper-plus-release.aar
```

```text
app/libs/piper-plus-release.aar
SHA-256: b43d4aeb46af952db7205106dfed68a51bab19fc8343370479a467caf9e3b688
```

上記の記録済みビルドと一致することは、固定したdigestを直接指定して検証します。

```bash
printf '%s  %s\n' \
  b43d4aeb46af952db7205106dfed68a51bab19fc8343370479a467caf9e3b688 \
  app/libs/piper-plus-release.aar | sha256sum -c -
```

`install_piper_aar.sh`が生成する`.sha256`は、導入後のローカルファイルが変化していないことを確認するための記録です。
入手元やrelease artifactの真正性を証明するものではありません。

AARを別の場所から導入または差し替える場合も、インストールスクリプトを使います。

```bash
cd /path/to/stack-chan-dock/apps/android-local-voice
./scripts/install_piper_aar.sh \
  /path/to/piper-plus/android/piper-plus/build/outputs/aar/piper-plus-release.aar
```

スクリプトはPiper用ONNX Runtimeの名前をRunAnywhere側と分離し、AARとSHA-256記録を更新します。
AAR本体はサイズと再配布条件を考慮して`.gitignore`の対象にしています。
AAR未配置でもプロジェクトはコンパイルできますが、TTSのロードは無効です。
AARは`com.piperplus.PiperPlus`をリフレクションで読み込むため、配置後はGradle Syncと再ビルドが必要です。

## 2. Androidアプリをビルドする

Android Studioでルートディレクトリを開くか、CLIを使います。

```bash
./scripts/dev.sh ./gradlew :app:assembleDebug
```

`gradle-wrapper.jar`はプロジェクトに含めています。
Gradle 9.5.0の配布ZIPは`gradle-wrapper.properties`に記録したSHA-256と照合します。

## 3. CoreS3をUSB接続する

CoreS3側は、stack-chan Firmwareの`feat/android-usb-audio` worktreeにある専用manifestを使います。

```bash
cd /path/to/stack-chan-firmware/firmware
source "$HOME/.local/share/xs-dev-export.sh"
npm ci
npm run build:android-usb-audio
npm run flash:android-usb-audio
```

書き込み後、Android端末をUSBホストとしてCoreS3へ接続します。
初回はアプリがUSBデバイスの利用許可を求めます。
「設定」→「ｽﾀｯｸﾁｬﾝの接続」でUSBの接続状態を確認し、必要なら「接続を再試行」を押します。
通信仕様と障害時の確認方法は[USB CDC v2 contract](../../contracts/usb-cdc-v2/README.md)を参照してください。

## 4. 端末上でセットアップする

1. 「会話の準備を始める」を押します。初期選択はE2Bです。別のモデルを使う場合は「設定で別のモデルを選ぶ」から変更します。
   会話データの取得、SHA-256検証、読み込み、初回の試運転、音声認識の準備が順に進みます。
   中断した会話データのダウンロードは次回実行時に続きから再開します。
   旧版のQwen3 4Bがアプリ内部に残っている場合は、新経路の準備成功後に削除して保存領域を回収します。
2. 「声を準備する」を押し、初回はつくよみちゃんコーパスの利用条件を確認します。
   アプリが音声モデル、設定JSON、辞書ZIPを取得し、SHA-256検証、辞書展開、Piper Plusの読み込みまで実行します。
   すでに声を保存してある場合は「保存した声を使う」を選べます。
3. 「スマホだけで話す」を押すか、CoreS3をUSB接続して利用を許可し「ｽﾀｯｸﾁｬﾝと話す」を選びます。
   スマホのマイクを使う場合、初回は会話画面でマイクの利用を許可し、改めて開始ボタンを押します。許可だけで録音は始まりません。
4. 一度話しかけて返事を聞きます。続けてやりとりしたい場合は自動会話に切り替えます。

任意のPiper Plus音声を使う場合は、設定画面の詳細設定からONNX、JSON、OpenJTalk辞書を取り込みます。

LLMはバックアップ対象外のアプリ内部ストレージ、Piper Plusのモデルと辞書は`files/piper-plus/`へ保存されます。
セットアップ後の推論、認識、合成はネットワークを使用しません。
LLM-HubやAI Edge Galleryなど、別アプリのインストールや起動は不要です。

## 設定でできること

| やりたいこと | 開く項目 |
|---|---|
| 声を選ぶ・試聴する | 「ｽﾀｯｸﾁｬﾝの声」から「声を選ぶ」。必要なデータを準備したら「スマホで音声を試聴」を押します。 |
| 自分の録音を残す・消す | 「自分の声を録音」。録音は端末内に保存します。「保存した録音」で元の録音を削除しても、作成済みの声は残ります。 |
| 速さ・会話の質・端末の情報を使う機能から選ぶ | 「会話の設定」でモデルと容量を確認し、変更後に「会話のデータを準備」を押します。 |
| 音声ファイルの手動取り込み・音声診断 | 「詳細設定」。手動取り込みはPiper選択時に利用できます。 |
| 外部ツールを使う | 「詳細設定」→「MCP接続先を追加」。実行時に必要な情報が接続先へ送られます。接続先URLを変更すると以前の認証トークンは引き継ぎません。 |

## モデル設定を変更する

LLMの取得情報は`model/GemmaModelManifest.kt`、ASRの取得情報は`model/ModelCatalog.kt`にあります。

| 用途 | 構成 |
|---|---|
| LLM | Gemma 4 E2B/E4B（LiteRT-LM、2,048 tokens）またはAgents A1 4B Q4_K_M（llama.cpp、実機上限2,048 tokens） |
| STT | sherpa-onnx Whisper Small multilingual、`language=ja`、4 CPU threads |
| VAD | android-vad WebRTC 2.0.10、20 ms frames |
| TTS | Piper Plus 1.13 / 2.0.1、VOICEVOX、sanoTTS-jp、Pocket TTS日本語（各モデルは別途準備） |

LLMは`.litertlm`形式をLiteRT-LM、Agents A1のGGUFをRunAnywhere llama.cppで実行し、会話制御からは`LocalLanguageModel`として扱います。
Agents A1のツール呼び出しはモデルアダプター内で処理し、ツールタグや思考タグをUIと音声合成へ渡しません。
現在のモデルURLはHugging Faceのrevisionへ固定し、ファイルサイズとSHA-256も固定しています。
別モデルへ差し替える場合は、形式だけでなくチャットテンプレート、thinking設定、MTP能力をアダプター側で確認してください。
既定のSTTは同梱されたsherpa-onnx 1.12.20を直接使います。
VADはWebRTC方式のため、外部モデルをダウンロードしません。
モデルごとのライセンスと再配布条件は、アプリ配布前に個別確認してください。

## テスト

プロジェクト構造と純Kotlin部分は次で確認できます。
`kotlinc`がない環境では、smoke testスクリプトが同等のGradle単体テストを実行します。

```bash
./scripts/dev.sh ./scripts/run_pure_kotlin_smoke.sh
python3 ./scripts/check_project.py
```

Android側の単体テストは、SDK環境で実行します。

```bash
./scripts/dev.sh ./gradlew :app:testDebugUnitTest
```

## 音声診断ファイル

通常は会話の診断録音と再生トレースを保存しません。開発者が明示的に `-PvoiceDiagnostics=true` を付けたデバッグビルドに限り、以下の診断が有効になります。既存の診断ファイルは自動削除されません。自分で保存した声の録音は別管理です。

診断時はWhisperへ渡した16 kHz PCMを、次の端末内ディレクトリへWAVとして保存します。

```text
/sdcard/Android/data/jp.stackchan.localvoicepoc/files/voice-diagnostics/recognition-captures/
```

同名のJSONには、自動VADまたはPush-to-Talkの区別、音声長、Whisperの生出力、除外後の認識結果、エラーを記録します。
WAVはpre-rollと終端無音を含め、Whisperへ実際に渡したbyte列と一致します。
保存件数は直近50件、WAV合計は50 MiBまでです。

TTS再生の調査記録は次へ保存します。

```text
/sdcard/Android/data/jp.stackchan.localvoicepoc/files/voice-diagnostics/playback-traces/
```

JSON LinesにはPiper入力sample数、24 kHz変換後のPCM長、送信frame数、`SPEAKER_END`、`SPEAKER_DONE`、`SPEAKER_ABORT`、終了理由を時系列で記録します。
再生が数秒で終了した場合は、`inputDurationMs`でPiperが返した音声長を確認し、`all_pcm_sent`、`speaker_end_sent`、`speaker_done_received`、`speaker_abort_sent`の順序から終了箇所を判定できます。
PCへ回収する場合は次のコマンドを使います。

```bash
adb pull /sdcard/Android/data/jp.stackchan.localvoicepoc/files/voice-diagnostics ./voice-diagnostics
```

## 検証状況

- Piper Plus v1.13.0 AARを組み込んだdebug APK生成は通過
- GradleによるdebugコンパイルでLiteRT-LM 0.14.0 APIとの整合を確認
- motorola razr 50 ultra上でRunAnywhere ONNXとPiper Plus JNIの同時ロードを確認
- motorola razr 50 ultra上で旧Qwen3経路の会話開始を確認
- 修正版Whisperの1秒無音デコードは1.19秒で、認識言語`ja`を確認
- Gemma 4 E2Bのダウンロード、GPUロード、応答生成をmotorola razr 50 ultraで確認
- Gemma 4 E4Bのダウンロード、GPUロード、応答生成をmotorola razr 50 ultraで確認
- 推奨Piper Plus音声の自動取得、検証、辞書展開、非無音PCM生成をmotorola razr 50 ultraで確認

詳細は[`docs/VALIDATION.md`](docs/VALIDATION.md)を参照してください。

## 次期設計

速度優先のLLM交換、ASR候補、発話区切り、Piper Plusの低遅延化、スタックチャンの表情とサーボ、物理操作を含む設計は[目標アーキテクチャ](docs/TARGET_ARCHITECTURE.md)にまとめています。

モデルの公表ベンチマークだけでは採用せず、motorola razr 50 ultra上のTTFT、生成速度、RTF、発熱で段階ごとに判定します。

## PoCの境界

CoreS3のマイクとスピーカー、または明示選択したスマホのマイクとスピーカーを使う半二重会話です。
USB発話の口パクと吹き出しは実装していますが、感情表現、サーボ同期、AEC、再生中の割り込み発話には対応していません。
基本的なUSB音声対話は実機で確認済みです。
80 ms送信と500 ms prebufferによる連続再生は、音量0の実機診断で8 kHz、16 kHz、24 kHzともstarvation 0回を確認しています。
Android実機では、変更後の可聴音、口パク、吹き出し、USB抜き差し、各Piperモデルのsample rateを再確認する必要があります。

## Android standalone conversation

The conversation screen now offers explicit smartphone-only or connected-device audio. See [Android standalone conversation and validation limits](docs/PHONE_MODE.md). The existing app ID, models, selected voice and USB mode are preserved.

## Pocket TTS Japanese

Pocket Japanese is also available as a fifth selectable engine in the private noncommercial evaluation APK. See [Pocket setup, model pins, lifecycle and validation limits](docs/POCKET.md). Existing engines, model files, settings and the evaluation application ID are retained.

## Irodori（NucBox）

[NucBoxで2ステップ版を動かし、Android Dockから使う](docs/irodori-nucbox.md)。

## sanoTTS

Piper PlusとVOICEVOXに加えてsanoTTS-jpを選択できます。公式モデルと辞書の準備、利用条件、CPU専用JNIのビルド、検証範囲は [docs/SANO.md](docs/SANO.md) を参照してください。

## 会話画面の回帰確認

ネイティブ依存物を配置した開発環境で、次のコマンドを実行します。

```bash
./scripts/dev.sh ./gradlew -PuiSnapshots :app:testDebugUnitTest --tests '*StackChanSnapshotTest'
./scripts/dev.sh ./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=jp.stackchan.localvoicepoc.ui.StackChanScreenTest
```

1行目は実機を使わず、Android 15 の日本語環境で 390 × 844 dp と 320 × 568 dp の画面を描きます。出力先は `app/build/reports/uiSnapshots/testDebugUnitTest/` です。空の画像はテストで検出します。文字の折り返し、画面下端の操作、表情と会話状態の対応は画像を見て確認してください。2行目は接続した端末で、固定データを使って画面操作を確認します。

### 実機で確認するシナリオ

- 新規利用時に、データ取得に必要な容量と規約を確認できる。途中で通信が切れても、その画面から再試行できる。既に準備したデータがあるときは、再起動しても同じ設定で開く。
- スマホだけで会話を始める。マイクの拒否、再許可を試し、許可だけで録音が始まらないことを確認する。「話しかける」から「話し終わった」を押し、音声で返事を聞く。
- 自動会話で二往復する。聞き取り中と音声再生中にそれぞれ停止し、録音・再生が続かないことを確認する。アプリをバックグラウンドにした場合も確認する。
- 本体を接続して会話し、途中でUSBを抜く。「再接続」と「スマホで話す」を別々に試す。意図せずスマホのマイクがオンにならないことを確認する。
- 声の試聴、録音、録り直しのキャンセル、保存と削除を行う。詳細設定の各機能が使えること、通常ビルドで新しい診断録音が残らないことを確認する。
- 初めて使う人に説明なしで試してもらい、最初の返事まで到達した人数と所要時間、つまずいた操作を記録する。機種ごとに起動時間、話し終わりから発声までの時間、長時間使用時の発熱と電池消費を測る。
