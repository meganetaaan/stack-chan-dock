"""Host checks of the same supervisor compiled into the pilot APK."""
from pathlib import Path
import shutil
import subprocess
import tempfile
import time
import unittest


@unittest.skipUnless(shutil.which("cc") and Path("/proc/self").exists(), "Linux host with C compiler required")
class SupervisorTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.bin = Path(directory.name) / "supervisor"
        subprocess.run(["cc", "-Wall", "-Wextra", "-Werror",
                        str(Path(__file__).with_name("gemma-supervisor.c")), "-o", str(self.bin)], check=True)

    def run_child(self, script):
        process = subprocess.Popen([self.bin, "/bin/sh", "-c", script],
                                   stdin=subprocess.PIPE, stdout=subprocess.PIPE, text=True)
        self.addCleanup(process.stdout.close)
        self.addCleanup(process.stdin.close)
        self.addCleanup(lambda: (process.kill(), process.wait()) if process.poll() is None else None)
        return process

    def assert_not_running(self, pid):
        stat = Path(f"/proc/{pid}/stat")
        for _ in range(100):
            try:
                if stat.read_text().rsplit(")", 1)[-1].split()[0] == "Z":
                    return
            except FileNotFoundError:
                return
            time.sleep(0.01)
        self.fail("runtime still running without its owner")

    def test_exit_code_propagates(self):
        self.assertEqual(self.run_child("exit 17").wait(timeout=3), 17)

    def test_closing_owner_pipe_stops_child(self):
        proc = self.run_child("echo $$; exec sleep 90")
        pid = int(proc.stdout.readline())
        proc.stdin.close()
        self.assertEqual(proc.wait(timeout=3), 0)
        self.assert_not_running(pid)

    def test_supervisor_kill_stops_child(self):
        proc = self.run_child("echo $$; exec sleep 90")
        pid = int(proc.stdout.readline())
        proc.kill()
        proc.wait(timeout=3)
        self.assert_not_running(pid)


if __name__ == "__main__":
    unittest.main()
