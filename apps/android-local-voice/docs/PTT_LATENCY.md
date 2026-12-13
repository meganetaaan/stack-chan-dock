# PTT の終了操作から応答までを測る

## 集計を再現する

`apps/android-local-voice` で Python 3.10 以降を使う。付属の入力はすべて合成データ。端末の測定値は含まない。

```sh
python scripts/test_ptt_latency.py -v
python scripts/ptt_latency.py scripts/fixtures/ptt.jsonl --acoustic scripts/fixtures/ptt.csv
```

`phone app stream warm` では成功 3 件、取消 1 件、外部計測 1 件、外部計測の欠測 2 件になる。

## Android で再試験する

[ビルド前提](ANDROID_INTEGRATION.md)を満たす環境で実行する。任意の環境変数 `VOSK_JA_ZIP` を公式 ZIP の絶対パスに設定すると、取込試験も走る。

```sh
./gradlew --max-workers=1 :app:testDebugUnitTest
./gradlew --max-workers=1 :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=jp.stackchan.localvoicepoc.ui.StackChanScreenTest
```

`DockPTT` は本文も PCM も出力しない。診断用 WAV・認識記録は voiceDiagnostics を有効にしたビルドだけに残る。共有用の計測結果には含めない。

## 同じ端末で比較する

1. 通常の debug APK に会話用モデルと Whisper を準備する。**スマホ** と **押して話す** を選び、マイクを許可する。端末、OS、ビルド、モデルの版、LLM 設定、TTS、音量、履歴の初期条件を記録する。
2. [Vosk の設定手順](PTT_VOSK.md)に沿い、まず追加モデルなしで従来の `whisper` を測る。次に同じ日本語 Vosk モデルで `batch` と `stream` を比較する。前者は終了後にデコードする。後者は録音中に開始する。Whisper との比較にはモデル変更の影響も含まれる。
3. 別の端末ウィンドウで次のコマンドを開始する。SERIAL は `adb devices` で確認した値に置き換える。UTF-8 を使う。最初の 1 行が過去のターンなら集計から外す。試験終了後に Ctrl+C で止める。

```sh
adb -s SERIAL logcat -T 1 -v raw -s DockPTT:I > turns.jsonl
```

4. 各ブロックの前にアプリを停止する。Vosk の一括処理を選ぶときは次の操作を行う。

```sh
adb -s SERIAL shell am force-stop jp.stackchan.localvoicepoc
adb -s SERIAL shell run-as jp.stackchan.localvoicepoc touch files/ptt-batch
```

5. 逐次処理に戻すときは停止後にフラグだけを消す。

```sh
adb -s SERIAL shell am force-stop jp.stackchan.localvoicepoc
adb -s SERIAL shell run-as jp.stackchan.localvoicepoc rm -f files/ptt-batch
```

6. アプリを開き、準備完了後に **話しかける** をタップする。固定位置の別のスピーカーから同じ入力音声を再生する。語尾の直後に **話し終わった** をタップする。応答が終わってから次の試行に進む。例として「はい」「今日は何曜日ですか」「東京の（一拍）天気を教えて」を使う。認識誤りや語尾欠けは件数を別記する。
7. 各ブロックでプロセス起動後の初回 PTT が `cold`、以降が `warm` になる。モデルのキャッシュ状態は別途記録する。一括、逐次、逐次、一括の順にブロックを繰り返す。各条件で 30 発話以上を目安に試行数をそろえ、温度と負荷を記録する。音声ファイル末尾の無音を測り、語尾で即座に終了する試行と区別する。失敗やログの抜けも試行表に残す。無音、短すぎる入力、取消、押し直しは別ファイルで試す。
8. USB は **接続端末** に切り替え、同じ試験を別に行う。USB 端子を使う場合は無線 adb で採取する。画面操作と対応 Host の物理操作を分ける。`fallback` は専用の群として扱う。

対応する CoreS3 は stack-chan リポジトリの `firmware/` で `npm run build:android-usb-audio-ptt` を使う構成。自動会話をオフにし、会話画面で頭上センサーに触れて録音し、離して確定する。スワイプで取り消す。通常のファームウェアでは画面の操作を使う。[契約](../../../contracts/usb-cdc-v2/README.md)どおり、物理操作の有効化には両端の対応が必要。

## 実出音を照合する

外部カメラとマイクで指とスピーカー音を同じ時間軸に記録する。各試行とログの `id` を一対一で記録する。画面の 2 回目のタップで指が離れたフレーム、または物理ボタンの解放から、応答音声の波形が最初に立ち上がるまでを測る。操作音を除外する。フレーム周期、音映像の同期誤差、マイク距離を記録する。音声や映像はログに含めない。

[CSV の例](../scripts/fixtures/ptt.csv)に従い、`id,physical_to_audible_ms` をヘッダーにする。判別できない試行は行を省く。外部計測がなければ `--acoustic` を省く。

```sh
python scripts/ptt_latency.py turns.jsonl --acoustic observations.csv
```

## 遅い区間を調べる

`System.nanoTime()` の差をターン内でミリ秒に変換する。`release` はアプリの終了コールバック、または Host の解放通知が Android に届いた時点。物理操作の時刻とはずれる。`release_to_lastPcm` は最終 PCM 取り込み、`release_to_firstAccept` は認識器へ最初のフレームを渡す直前までの符号付き時間。負なら終了操作より早い。

1. `release_to_final` で末尾の取り込みと認識確定にかかった時間を比較する。
2. `final_to_text` と `text_to_sentence` で LLM の最初のテキストと読み上げ可能な最初の文までの待ちを分ける。
3. `sentence_to_tts` と `tts_to_queued` で最初の合成 PCM と出力キュー投入までを分ける。`release_to_queued` はここまでの合計。実出音を示す値は外部計測の `physical_to_audible` だけ。スマホは AudioTrack.write が最初に正の書込数を返した時点、USB は最初の PCM フレームを送信待ちキューに入れた時点を記録する。USB 受領後のバッファ待ちも実出音に影響する。

`ok` の各区間を昇順に並べ、件数に 0.50、0.95 を掛けて切り上げた順位を表示する。少数例の p95 は最大値になることがある。全成功例で 5 区間がそろう場合だけ、中央値が最大の区間を `largest_stage_p50` に示す。各区間の p95 は足し合わせない。

`failed` は取消を含む非成功件数。`missing` は成功例のうち区間を計算できない件数。`invalid` は不正な JSON、時刻の逆転、重複 ID などで除外した行数。`unmatched_acoustic` は成功例に対応しない CSV 行数。ログ自体がない試行は試行表と突き合わせる。

## PC での認識区間の検証

Windows x64 の Ryzen 7 PRO 6850H、JVM 21、Vosk デスクトップ版 0.3.45、日本語 small 0.22 で `ConversationEngine.startPushToTalk` と `stopPushToTalkAndProcess` を通した。Android 版は Vosk 0.3.75 を使う。LLM と読み上げ、出力はテスト用の代替実装で、実音は出さない。ログの `no_audio` はこの条件を表す。

入力は Microsoft Haruka Desktop の「今日はいい天気ですね。」を 16 kHz モノラル PCM16 LE にしたもの。末尾のゼロ 700 ms を切り、残る 22,960 サンプルを 20 ms ごとに実時間で渡した。最終フレームは 240 サンプル。PCM の SHA-256 は `3a2268f12f7cb2a0f8ad50cf31ab48911d9eb3c66c3384468be2e2d718783483`。

一括と逐次を交互に各 11 回、プロセスを変えて 2 セット実行した。各セットの最初の 1 組を除外した。単語間の空白を除くと 40 件すべてで認識文が期待文と一致した。

| 終了操作から認識確定まで | 件数 | p50 | p95 | 最小から最大 |
| --- | ---: | ---: | ---: | ---: |
| Vosk 一括 | 20 | 1,480 ms | 1,830 ms | 1,424〜1,916 ms |
| Vosk 逐次 | 20 | 288 ms | 492 ms | 240〜617 ms |

一括では終了から最初の PCM を認識器に渡すまでの p50 が 168 ms、その後のデコードと確定が 1,310 ms だった。逐次では最初の PCM を終了の約 1,276 ms 前に渡し、入力とデコードが重なった。末尾に 700 ms の無音を残すと、逐次の終了後の待ちは約 10 ms に縮む。この差があるため語尾を揃えて比較する。

この検証は 1 種類の合成音声による認識区間だけを対象とした。Android の従来の Whisper、端末の冷起動、実際のマイク、LLM、TTS、USB 転送、実出音への効果は未測定。
