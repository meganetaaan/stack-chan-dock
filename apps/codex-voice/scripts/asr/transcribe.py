"""Read one 16 kHz mono s16le utterance from stdin, print one UTF-8 transcript."""
from pathlib import Path
import sys

import numpy as np
from pywhispercpp.model import Model

model_path = Path(__file__).resolve().with_name('ggml-small-q5_1.bin')
if not model_path.is_file():
    raise SystemExit('Local model is missing')
raw = sys.stdin.buffer.read(32000 * 120 + 1)
if not raw or len(raw) % 2:
    raise SystemExit('Expected 1 to 1920000 whole PCM samples')
samples = np.frombuffer(raw, dtype='<i2').astype(np.float32) / 32768
if np.max(np.abs(samples)) < 0.01:
    raise SystemExit('No speech signal')
samples = np.pad(samples, (0, max(0, 17600 - samples.size)))
model = Model(str(model_path), language='ja', n_threads=4, no_context=True,
              print_progress=False, print_realtime=False, print_timestamps=False)
text = ''.join(segment.text for segment in model.transcribe(samples)).strip()
sys.stdout.buffer.write((text + '\n').encode('utf-8'))
