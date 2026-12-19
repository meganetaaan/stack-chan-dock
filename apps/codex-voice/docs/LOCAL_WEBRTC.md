# CoreS3 WebRTC でローカル音声会話を試す

同じ信頼できる LAN に置いた PC と dock_rtc Mod 1 台で使う実験用の構成。接続交渉は平文 HTTP のため、インターネットに公開しない。ログには応答文や認識結果が残る。認証情報はリポジトリ外のファイルに置き、鍵入りの Mod を公開しない。

1. Node.js 24 でこのアプリのディレクトリから npm ci と npm run build を実行する。
2. PC の LAN IPv4 とポート 8787 を Mod に設定する。機体専用のランダムな 32 バイトを 64 桁の 16 進数にし、Mod と PC 側の device.key に同じ値を設定する。
3. localhost に llama.cpp b13507 の llama-server を用意する。Gemma 4 E4B IT Q4_0 と対応する音声用 mmproj を使う。機体とは別の鍵を gemma.key に保存する。
4. Irodori CPU 0.2.0 の irodori-tts-v5-pdd2 をループバックの 18765 番に起動する。音声名 dock、24 kHz PCM、専用鍵 voice.key を使う。

次の例ではシェル変数にモデル、鍵、LAN アドレスを指定する。サーバーと Dock は別の端末で起動する。

~~~sh
llama-server --offline --no-webui --host 127.0.0.1 --port 35851 --api-key-file "$KEYS/gemma.key" --alias dock-gemma --model "$MODEL" --mmproj "$MMPROJ" --no-mmproj-offload --parallel 1 -c 2048 -t 6 --temp 0 --seed 17 --reasoning off
~~~

~~~sh
export STACKCHAN_IRODORI_URL=http://127.0.0.1:18765
export STACKCHAN_IRODORI_TOKEN_FILE="$KEYS/voice.key"
node dist/src/peer/local-ptt.js "$LAN_IP" "$KEYS/device.key" "$KEYS/gemma.key" --gemma
~~~

PTT ready が出たら画面下部を長押しして話し、離す。16 kHz PCM を押下中から 240 ms ごとに送り、終了後に一度だけ確定する。発話ごとに独立し、入力の文字起こしや履歴を保存しない。口の動きと声、語尾、待機表示に戻ってから次の発話も確認する。

比較には録音済みのモノラル 16 kHz PCM16 WAV を使う。Hub を止め、推論と合成のサーバーを起動して実行する。

~~~sh
node scripts/bench-direct.mjs "$WAV" "$KEYS/gemma.key" direct,batch 5
~~~

first は入力終了から PC で最初の合成 PCM が得られるまでのミリ秒数。実機の再生開始までの時間は含まない。通常の USB 起動はそのまま使える。

## Windows で文字起こしを確認する場合

uv を用意し、PowerShell から scripts/asr/setup.ps1 を実行すると、専用の Python 環境と Whisper small の量子化モデルを取得する。機体の鍵と IP は上と同じものを使う。

~~~powershell
node dist/src/peer/local-ptt.js $LAN_IP "$KEYS/device.key" scripts/asr
~~~

このモードは認識結果を端末に表示する。末尾に --conversation を追加すると、127.0.0.1 の 18932 番に用意した OpenAI 互換の dock-qwen と会話できる。音声は Irodori 設定があればその設定を使い、なければ Microsoft Haruka Desktop を使う。

## 接続範囲

CoreS3 Mod は押下中だけマイクを有効にする。Dock は音声とボタンの到着順のずれを吸収するため、開始前最大 400 ms の受信音声と、終了後の無音判定までの音声を使う。別の送信機を使う場合も、ボタンを離したときは無音に切り替える。キャンセルで応答生成を止めても、すでにローカル推論サーバーに送った音声は取り消せない。

上記の local-ptt は Codex のワークスペースに接続しない。通常の Codex アプリを外部 Hub に接続する場合に限り、STACKCHAN_DOCK_HUB、STACKCHAN_DOCK_DEVICE、STACKCHAN_DOCK_TOKEN に加えて STACKCHAN_DOCK_TRUST_WORKSPACE_PEER=1 が必要。Hub が選んだ機体から音声でワークスペースを操作できるため、接続先と機体の両方を信頼できる場合だけ有効にする。この経路では機体上での承認操作に対応しておらず、承認要求は拒否する。承認が必要な作業には USB 接続を使う。

## Stack-chan Hub にセルフホストの会話ランタイムを登録する

### PC Dock でペアリングする

Gemma と Irodori を起動し、下の例と同じ Irodori と CA の環境変数を指定する。認証情報は平文で保存するので、保存先はリポジトリ外の本人だけが読み書きできるフォルダーにする。Windows では事前にアクセス権を設定する。

~~~powershell
node dist/src/peer/pair-ui.js $HUB_ORIGIN "$KEYS/gemma.key" $LAN_IP "$KEYS/pairing" 18789
~~~

1. この PC で http://127.0.0.1:18789/ を開き、表示された Hub の接続先を確認する。
2. Hub のランタイム管理画面で登録し、発行されたコードを PC Dock に入力する。
3. Hub で機体とエージェントを割り当てる。PC Dock は 3 秒ごとに割り当てを確認し、会話用のプロセスを起動する。オンラインは Hub への登録完了を示す。機体の Hold to talk 表示を待って話す。

再起動後は保存済みの認証情報で接続する。Hub で登録を解除すると会話用のプロセスは停止する。別のランタイムへ変更する場合は PC Dock で再ペアリングし、不要な旧登録を Hub で解除する。

### 固定設定のノードを直接起動する場合

Hub で機体のエージェントに専用のセルフホストノードを割り当てる。ノードの認証情報はリポジトリ外の provider.key に保存する。機体用の鍵と混用しない。Gemma と Irodori は上記と同じ設定で先に起動する。簡易 LAN Hub は起動しない。

~~~powershell
$env:STACKCHAN_IRODORI_URL = 'http://127.0.0.1:18765'
$env:STACKCHAN_IRODORI_TOKEN_FILE = "$KEYS/voice.key"
# プライベート CA を使うときだけ、起動前にその証明書を指定する
$env:NODE_EXTRA_CA_CERTS = "$KEYS/hub-ca.pem"
node dist/src/peer/hub-ptt.js $HUB_ORIGIN $DEVICE_ID "$KEYS/provider.key" "$KEYS/gemma.key" $LAN_IP
~~~

HUB_ORIGIN はパスを含まない HTTPS オリジン、DEVICE_ID は Hub に登録した機体の UUID、LAN_IP は機体から到達可能な PC の現在のプライベート IPv4 アドレス。Node.js でサーバー証明書を検証する。実行中は生成された応答文が端末に表示される。

- 起動時と再接続時に POST /provider/v1/ticket でチケットを取得する。長期認証情報はこの HTTPS 要求の Authorization ヘッダーだけに使う。
- WSS /provider/v1/dock に使い切りのチケットで接続する。接続 URL のクエリはログに残さない。登録する capability は webrtc.ptt.v1、同時セッション数は 1。Hub registered が表示されてから機体を接続する。
- Hub が仲介するのは接続制御と SDP。音声はプライベート IPv4 の UDP host 候補を使う WebRTC で機体と直接交換する。クラウド推論や TURN への自動切り替えはない。PTT ready と decoded Opus がそろったら会話を試す。
- セッション終了時は待ち受けに戻る。10 秒ごとに ping を送り、35 秒間 pong が届かない場合は接続を破棄して再登録する。接続が失われたセッションは再利用しない。終了は Ctrl+C。
