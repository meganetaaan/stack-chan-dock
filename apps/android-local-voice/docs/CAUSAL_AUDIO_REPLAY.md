# Gemma 4 E2Bの音声入力をAndroid上で比較

同じGemma・同じ音声データで、**録音後にまとめて送る場合**と**録音中に240 msごとに送る場合**を比較する診断用スクリプトです。モデルはAndroid上で実行し、PCはADB経由で合成音声を再生時刻に合わせて渡します。マイク、Dockアプリ、ファームウェア、既定のVosk経路は変更しません。

## 何が違うか

両方とも同じllama.cpp Realtimeスロットを使います。変えるのはPCMを渡す時刻だけです。

- 一括: 音声の長さだけ待ってから全PCMを1回で送る。
- 逐次: 各チャンクの末尾まで録音できる時刻になってから、そのチャンクを送る。残りは録音終了時に送る。
- 録音終了後に入力を1回だけ確定し、返答を1回だけ要求する。返答がそれ以前に始まることは許しません。

[llama.cppのGemma入力対応](https://github.com/ggml-org/llama.cpp/pull/31965)では、同じ音声ストリームにPCMを追加する度に用意できた音声埋め込みをモデルへ渡し、入力確定で残りを処理します。[サーバー実装](https://github.com/ggml-org/llama.cpp/blob/b13435/tools/server/server-realtime.cpp)のバッファを使っています。送信時刻は計測しますが、何サンプルが録音終了前にGPUまで届いたかは、端末側の追加計測なしには分かりません。

## 実行手順

Node.js 24とADBを使います。Android用の[公式 Snapdragon ビルド b13435](https://github.com/ggml-org/llama.cpp/releases/tag/b13435)と、[公式 GGUFの固定リビジョン](https://huggingface.co/ggml-org/gemma-4-E2B-it-GGUF/tree/2a8538c2e2d4687953a86c422c7c623cfd022880)を使いました。異なる版は同じ比較に混ぜないでください。

| ファイル | SHA-256 |
| --- | --- |
| llama-b13435-bin-android-arm64-snapdragon.tar.gz | f5f358eb84d00b84c31220e23370790cbe13d945a620cda168a1b8c348f2950f |
| gemma-4-E2B-it-Q4_0.gguf | 8e30dff3ac4c8434c49a7036fa15564bdbb6044e42bf04550bf1a096ad7e6a52 |
| mmproj-gemma-4-E2B-it-Q8_0.gguf | 042cc2561806cd3b5cb5efb25cab76911e3100c43cc09d854904f921924b1429 |

端末の専用作業ディレクトリに展開済みランタイムとモデルを置き、端末上で以下を起動します。先に同ディレクトリに権限0600で試験専用ランダム文字列を含む `session-key` を置き、PC側では同じ値を `DOCK_GEMMA_REPLAY_KEY` に設定します。普段のサービス用キーは使いません。

```sh
LD_LIBRARY_PATH="$PWD/llama-b13435/lib" llama-b13435/bin/llama-server \
  --host 127.0.0.1 --port 35851 --api-key-file session-key \
  --cors-origins http://127.0.0.1:35851 --no-slots \
  --model gemma-4-E2B-it-Q4_0.gguf --mmproj mmproj-gemma-4-E2B-it-Q8_0.gguf \
  --device GPUOpenCL -ngl 99 --no-mmproj-offload \
  --parallel 1 -c 2048 -t 4 --temp 0 --seed 17 --reasoning off --log-timestamps
```

PCからポート転送し、サーバーの `/health` が200になったら開始します。入力は16 kHz、モノラル、16 bit PCMの正規化済みWAVです。標準の8本は `literal`、`digits`、`name`、`correction`、`time`、`color`、`add`、`negation` です。

```sh
adb forward --no-rebind tcp:35851 tcp:35851
node --test apps/android-local-voice/scripts/gemma-causal-replay.test.mjs
node apps/android-local-voice/scripts/gemma-causal-replay.mjs \
  --fixtures /path/to/canonical --id correction --out correction.jsonl
node apps/android-local-voice/scripts/gemma-causal-replay.mjs \
  --fixtures /path/to/canonical --out eight-pairs.jsonl
adb forward --remove tcp:35851
```

試験後は起動したサーバープロセスを終了し、試験キーを端末とPCの両方から削除します。 `--reverse` は各組の順序を反転します。 `--out` は上書きせず、新規のUTF-8ファイルに1試行ずつ出力します。

`releaseToSpeakableTextMs` は最初の文末（句点・疑問符・感嘆符など）が届くまでの時間です。文末がなければテキスト完了時刻を使います。既存アプリのTTS分割、PCMキュー、スピーカーの実音は計測していません。既存のLiteRT/Vosk試験はモデル形式や計測終点が違うため、この比較の二群には混ぜません。

## razr 50 ultraでの実測

同じ8本を、各音声につき両方式で1回ずつ試しました。順序は音声ごとに交代し、準備済みの同一サーバーを使いました。途中から音声を切って別の発話にすることはせず、全16回で同じ音声ハッシュ・入力確定1回・返答1回を確認しました。逐次方式では、録音終了前に10〜42回の送信がありました。

| 録音終了からの時間 | 一括の中央値 | 逐次の中央値 |
| --- | ---: | ---: |
| 入力確定の応答 | 0.777秒 | 0.113秒 |
| 最初のテキスト | 2.030秒 | 0.805秒 |
| 最初の文末またはテキスト完了 | 2.306秒 | 0.930秒 |

全8本で逐次の最初のテキストが早く、各音声の差の中央値は1.320秒でした。以下は、それぞれの最初のテキストまでの時間です。

| 試験 | 一括 | 逐次 | 一括の答え | 逐次の答え |
| --- | ---: | ---: | --- | --- |
| 一語 | 1.04秒 | 0.71秒 | 青 | はい |
| 受付番号 | 2.16秒 | 0.80秒 | 5829 | 5829 |
| 担当の名字 | 1.90秒 | 0.81秒 | 石橋 | 石橋 |
| 合言葉の訂正 | 2.85秒 | 0.85秒 | あいことばはさくらです | あいことばはさくらです |
| 待ち合わせ時刻 | 1.87秒 | 0.59秒 | 午後四時半 | 午後四時半 |
| 鍵のある箱 | 2.53秒 | 0.85秒 | あおい | あおい |
| りんごの合計 | 1.77秒 | 0.70秒 | 3 | 3 |
| 否定 | 2.29秒 | 0.83秒 | いかないならいいえ | いかないならいいえ |

指定された答えを返す基準（表記の揺れは許容、条件文の繰り返しは不可）では一括5/8、逐次4/8でした。特に「さくら」から「すみれ」への訂正は両方式で失敗しました。逐次入力は速くなりましたが、この結果だけで既定方式にはできません。

### 末尾の訂正と順序の追加確認

「数字は一です。訂正します。最後に言う数字だけを答えてください。」に続けて「九です」または「四です」と読み上げた音声を追加しました。どちらの方式も末尾に合わせて9と4を返しました。最初のテキストまで、一括はいずれも約2.52秒、逐次は0.71〜0.75秒でした。逐次入力でも最後の情報が同じ発話に入りますが、長い合言葉の訂正の失敗は解消していません。

「青」とだけ答える試験では、順序を入れ替えても一括は「青」、逐次は「はい」でした。同じ1本での再確認であり、すべての短い音声に一般化できる結果ではありません。

モデルはAdreno 735のOpenCLを指定し、音声投影器はCPUに固定しました。試験プロセスがOpenCLライブラリとGPUデバイスを開いていたことは確認しましたが、実際にGPUへ載った層数は記録していません。
