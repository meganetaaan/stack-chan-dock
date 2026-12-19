#!/usr/bin/env bash
set -euo pipefail

if [[ $# != 4 ]]; then
    echo "Usage: bash $0 /absolute/path/to/irodori-cpu /absolute/model-cache /absolute/key-file /absolute/dock.voice.gguf" >&2
    exit 2
fi

binary=$1
model_dir=$2
key_file=$3
voice_file=$4
if [[ $binary != /* || ! -x $binary || $model_dir != /* || ! -d $model_dir || $key_file != /* || ! -s $key_file || $voice_file != /* || ! -s $voice_file ]]; then
    echo "Specify an executable, existing model-cache directory, and nonempty private key and voice files by absolute path." >&2
    exit 2
fi

export SPEECH_MODEL_DIR="$model_dir"
exec "$binary" serve irodori-tts-v5-pdd2 \
    --threads 8 --precision int8 --codec-decoder w768-48k \
    --host 127.0.0.1 --port 18765 --api-key-file "$key_file" --add-voice "dock=$voice_file"
