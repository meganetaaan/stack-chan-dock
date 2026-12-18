# Android DockでGemmaの逐次音声を試す

「設定 → 押して話すときの音声認識」で「Gemmaの逐次入力を使う」を選びます。同じ画面からVoskへ戻せます。端末ごとに保存されます。アプリを初めて開く人の既定は変えていません。

Gemmaモードは押して話す操作だけを置き換えます。自動会話はこれまでの経路のままです。GemmaモードはMCPツールを使わず、前の会話の内容を次の発話に渡しません。現在選択した音声合成とPhone/Dockの音声出力はそのまま使います。Gemmaに接続できない場合は、Voskに自動で切り替えず会話を止めます。

## 試験用ランタイムを用意する

この版は開発用の接続です。アプリとは別に、同じAndroid端末上でllama.cppを起動します。PCを推論サーバーとして使う構成ではありません。アプリにAndroid用ランタイムやモデルの配布・自動起動は含みません。端末を再起動しても設定は保持されますが、ランタイムの再起動が必要です。

1. [リプレイ手順](CAUSAL_AUDIO_REPLAY.md)の固定版llama.cppとGemmaファイルを使い、SHA-256を確かめてから、デバッグ用の端末内作業ディレクトリに置きます。
2. 試験専用のランダムな小文字16進文字列を生成し、ランタイム側の `session-key` と、**アプリの** `no_backup/causal-gemma-loopback-key` に同じ32〜64文字を保存します。両方を読み書き権限0600にします。開発用アプリの保存先は `adb shell run-as jp.stackchan.localvoicepoc --user <Androidのユーザー番号> pwd` で確認できます。ほかのキーを流用しません。
3. リプレイ手順のサーバー起動コマンドを使います。待受先を `127.0.0.1:35851` から変更せず、 `--api-key-file` を必ず指定します。アプリから使うだけならADBによるポート転送は不要です。
4. アプリの設定でGemmaを選び、押して話します。接続に失敗する場合はランタイムを確認してください。別端末やクラウドに送る設定はありません。

同じ端末を信頼できる開発環境に限って使います。ループバックのベアラー認証は、アプリが接続先のプロセスをOSの身元情報で確認する仕組みではありません。一般配布の前には、別アプリと音声経路を共有しないアプリ内ランタイムに切り替える必要があります。

## 同じ合成音声で測る

端末のデバッグ用保存先 `files/ptt-gemma-fixtures` に正規化済みの合成WAVを置き、手動で1本または全8本を流します。実際のマイクは使いません。以下の `-e pttMode` を `vosk` に変えて同じ音声を比較できます。計測の出口は両方ともPiperとAndroidの再生キューです。

```sh
adb shell am instrument --user 10 -w \
  -e class 'jp.stackchan.localvoicepoc.conversation.CausalAudioDevicePilotTest#replayFixtureThroughCausalOrVoskPtt' \
  -e causalAudioPilot true -e pttMode gemma -e fixture digits \
  jp.stackchan.localvoicepoc.gemmapilot/androidx.test.runner.AndroidJUnitRunner
```

`fixture` には `digits`、`name` など、または `all` を指定できます。ログの `DockGemmaCausalPilot` から、入力終了、最初の返答、合成と再生キューまでの差を取り出せます。音量設定には触れません。再生キューの時刻と、スピーカーから実際に聞こえた時刻は別です。
