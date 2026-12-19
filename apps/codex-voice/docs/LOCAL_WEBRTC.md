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
