# 押して話すときに日本語を逐次認識する

## 設定する

1. いつもの会話モデル、Whisper、読み上げ音声を準備する。
2. **設定** の **押して話すときの音声認識** で **公式 ZIP をダウンロード** を押す。ブラウザーで [vosk-model-small-ja-0.22.zip](https://alphacephei.com/vosk/models/vosk-model-small-ja-0.22.zip) を保存する。[日本語モデルの配布条件は Apache 2.0](https://alphacephei.com/vosk/models)。
3. **日本語 ZIP を取り込む** で ZIP をそのまま選ぶ。アプリは 49,704,573 バイトと SHA-256 `efa092d280153a77615e9e0c7d7283e93e600de3d19d3bec686c57ef19d52eac` を検証してから、アプリ専用領域に展開する。
4. **Vosk 日本語（逐次）** と表示されたら会話画面に戻り、自動会話をオフにする。**話しかける** を押し、話し終えたところで **話し終わった** を押す。
5. 元に戻すには **Whisper に戻す** を押す。再開は **Vosk を使う**。設定は再起動後も残る。

モデルの入手時だけ通信が必要。認識は端末内で行う。自動会話は引き続き Whisper を使う。使えるモデルがない場合も Whisper を使う。認識器の初期化や処理に失敗した場合は、同じ録音を先頭から Whisper に渡し、計測では `fallback` に分ける。空の認識結果は送信しない。録音の下限 250 ms と上限 30 秒は従来どおり。

## 音源と確定条件

スマホの AudioRecord と Dock の USB マイクはともに 16 kHz モノラル PCM16 LE を渡す。Vosk が途中の無音で区切った認識文はそのターン内に保持する。終了操作で入力を閉じ、残りの PCM と最終結果を合わせてから一度だけ会話を始める。USB では MIC_STOPPED まで受け取る。取消時には未確定の文を破棄する。Vosk モデルは初回にロードし、エンジンを閉じるまで保持する。Whisper と同時に常駐するため、実機試験ではメモリー使用量も記録する。

[Android SpeechRecognizer](https://developer.android.com/reference/android/speech/SpeechRecognizer) の端末内認識は API 31 以降。API 33 以降は [RecognitionSupport](https://developer.android.com/reference/android/speech/RecognitionSupport) で日本語の導入状態を調べられる。通常の端末マイクなら stopListening 後に最終結果またはエラーを待てる。[途中結果](https://developer.android.com/reference/android/speech/RecognitionListener#onPartialResults(android.os.Bundle)) は一度も届かない場合がある。

このアプリは API 26 から対応する。API 33 の [EXTRA_AUDIO_SOURCE](https://developer.android.com/reference/android/speech/RecognizerIntent#EXTRA_AUDIO_SOURCE) を認識サービスが無視すると、USB 音声を指定しても端末マイクを開く可能性がある。EXTRA_PREFER_OFFLINE も実装に依存する。両音源を同じ条件で認識するため、明示的に PCM を受ける Vosk を採用した。既存の Sherpa Whisper Small は OfflineRecognizer で、発話全体に対する decode が必要。

[応答時間の測定手順](PTT_LATENCY.md) と [物理操作の USB 契約](../../../contracts/usb-cdc-v2/README.md) を参照。
