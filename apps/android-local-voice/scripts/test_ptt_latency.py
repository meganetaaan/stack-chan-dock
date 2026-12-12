import json
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

HERE = Path(__file__).resolve().parent
LOG = HERE / "fixtures/ptt.jsonl"
CSV = HERE / "fixtures/ptt.csv"


def cli(*args):
    return subprocess.run(
        [sys.executable, HERE / "ptt_latency.py", *args], capture_output=True, text=True
    )


class LatencyTest(unittest.TestCase):
    def test_replay(self):
        result = cli(LOG, "--acoustic", CSV)
        self.assertEqual(result.returncode, 0, result.stderr)
        output = result.stdout
        self.assertIn("invalid=0", output)
        self.assertIn("phone app batch cold", output)
        self.assertIn("usb host whisper warm", output)
        self.assertIn("phone app stream warm\nturns=4 failed=1 cancelled=1 ok=3", output)
        self.assertIn("release_to_queued n=3 missing=0 p50_ms=580.000 p95_ms=590.000", output)
        self.assertIn("release_to_lastPcm n=3 missing=0 p50_ms=-5.000 p95_ms=5.000", output)
        self.assertIn("physical_to_audible n=1 missing=2 p50_ms=742.500", output)
        self.assertIn("largest_stage_p50=final_to_text", output)
        self.assertIn("unmatched_acoustic=0", output)

    def test_partial_trace_invalid_and_duplicate(self):
        row = json.loads(LOG.read_text().splitlines()[0])
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "log"
            path.write_text("\n".join([
                "--------- beginning of main", '{"other": 1}', '{"id":',
                json.dumps(dict(row, releaseNs=True)), json.dumps(dict(row, finalNs=1)),
                json.dumps(dict(row, sentenceNs=None)), json.dumps(row),
            ]))
            result = cli(path, "--acoustic", CSV)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn("invalid=4", result.stdout)
        self.assertIn("text_to_sentence n=0 missing=1", result.stdout)
        self.assertNotIn("largest_stage_p50", result.stdout)
        self.assertIn("unmatched_acoustic=1", result.stdout)
        self.assertIn("physical_to_audible n=0 missing=1", result.stdout)

    def test_bad_acoustic_rows(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "samples.csv"
            header, row = CSV.read_text().splitlines()
            for ms in ("-1", "nan", "inf", "duplicate"):
                with self.subTest(ms=ms):
                    data = row + "\n" + row if ms == "duplicate" else row.replace("742.5", ms)
                    path.write_text(header + "\n" + data)
                    self.assertNotEqual(cli(LOG, "--acoustic", path).returncode, 0)


if __name__ == "__main__":
    unittest.main()
