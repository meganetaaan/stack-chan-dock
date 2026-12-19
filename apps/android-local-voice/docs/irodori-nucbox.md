# IrodoriをNucBoxで動かす

Android Dockの音声設定で「Irodori（NucBox）」を選ぶと、返答テキストをNucBoxのTTSに送ります。マイク音声は送信しません。既存の声は変更されず、Irodoriを使わない場合はサーバー不要です。

## NucBoxで起動

評価で使った [irodori-cpu v0.2.0](https://github.com/nyosegawa/irodori-cpu/releases/tag/v0.2.0) と、DeNAのIrodori v5 PDD 2-stepのQ8モデルを使います。モデルは約1.76 GBです。配布ファイルのチェックサムを確認し、同じモデルを別の場所に重複ダウンロードしないでください。

WSLで、ランタイムと既存モデルを指定します。アクセストークンは端末で生成し、読み取り権限を限定したファイルに1行で保存してください。リポジトリには置きません。自分の録音、同意を得た録音、または合成音声を使って `dock.voice.gguf` を作ります。複数文でも声を保てるよう、Dockは `dock` という名前の登録済み音声を使います。

```sh
export SPEECH_MODEL_DIR=/absolute/path/to/model-cache
/path/to/irodori-cpu voice --model irodori-tts-v5-pdd2 reference.wav /absolute/path/to/dock.voice.gguf
bash scripts/serve-irodori.sh /path/to/irodori-cpu "$SPEECH_MODEL_DIR" \
  "$HOME/.config/irodori/dock-key" /absolute/path/to/dock.voice.gguf
```

スマホから利用する場合は、スマホが信頼する証明書のある**既存の非公開HTTPSプロキシ**で、そのポートに接続できるようにします。平文のポートをLANやインターネットには公開しません。プロキシは `Authorization` と `X-Sample-Rate` を通し、音声データをバッファせず中継してください。テスト用のAndroidエミュレータでは、ホスト側のローカルサービスへ到達できる場合に限り `http://10.0.2.2:18765` も使えます。

## Dockで選ぶ

1. 設定の「ｽﾀｯｸﾁｬﾝの声」で「Irodori（NucBox）」を選びます。
2. 接続先のHTTPS URL（パスなし）とアクセストークンを入れ、「接続を確認して保存」を押します。トークンはアプリの非公開設定に保存します。
3. 「接続済み」になったら試聴します。会話を始める前からサーバーを常駐させてください。

Irodoriが使えないときは元の声を選び直せます。音声を途中から別エンジンで再開することはありません。停止するとDock側の接続と再生を止めます。サーバー側で開始済みの合成は、切断後もしばらく続くことがあります。

検証時は、TTSに文が渡った時刻、最初のPCM、実際の出音をわけて確認してください。NucBox単独の測定値には、スマホへの転送とUSB再生は含まれません。
