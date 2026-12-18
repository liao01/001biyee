import subprocess
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]


def git(*args):
    return subprocess.run(["git", *args], cwd=ROOT, check=True, capture_output=True, text=True).stdout


class ShellLineEndingTests(unittest.TestCase):
    """部署脚本在 Linux 中执行；Windows 检出（core.autocrlf=true）曾把 CRLF 打进前端镜像导致容器反复重启。"""

    def test_every_tracked_shell_script_is_forced_to_lf_on_checkout(self):
        scripts = [line for line in git("ls-files", "*.sh").splitlines() if line]
        self.assertTrue(scripts)
        for script in scripts:
            with self.subTest(script=script):
                self.assertTrue(git("check-attr", "eol", "--", script).strip().endswith("eol: lf"))

    def test_shell_scripts_are_stored_without_carriage_returns(self):
        for line in git("ls-files", "--eol", "*.sh").splitlines():
            with self.subTest(entry=line):
                self.assertTrue(line.startswith("i/lf"), line)


if __name__ == "__main__":
    unittest.main()
