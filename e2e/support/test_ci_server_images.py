"""Exercise the image-cache fallback without accessing Docker or the registry."""

import os
from pathlib import Path
import subprocess
import tempfile
import unittest

SCRIPT = Path(__file__).resolve().parents[1] / "ci-server-images.sh"
DOCKER = """#!/usr/bin/env python3
import os
from pathlib import Path
import sys

args = sys.argv[1:]
root = Path(os.environ["FAKE_DOCKER"])
state = root / "images"
have = set(state.read_text().splitlines()) if state.exists() else set()
with (root / "calls").open("a") as out:
    out.write(" ".join(args) + "\\n")
if args[:2] == ["compose", "-f"]:
    print("server:test\\ndb:test\\nredis:test")
elif args[:2] == ["image", "inspect"]:
    sys.exit(0 if args[2] in have else 1)
elif args[0] == "pull":
    if args[1] == "db:test" and not (root / "failed_once").exists():
        (root / "failed_once").touch()
        sys.exit(1)
    have.add(args[1])
    state.write_text("\\n".join(sorted(have)))
elif args[0] == "save":
    Path(args[2]).write_text("\\n".join(args[3:]))
elif args[0] == "load":
    have.update(Path(args[2]).read_text().splitlines())
    state.write_text("\\n".join(sorted(have)))
else:
    sys.exit(2)
"""


class ServerImageCacheTest(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.addCleanup(self.directory.cleanup)
        self.root = Path(self.directory.name)
        self.archive = self.root / "cached-images.tar"
        self.env = dict(os.environ, FAKE_DOCKER=str(self.root),
                        PATH=f"{self.root}:{os.environ['PATH']}")
        for name, content in [("docker", DOCKER), ("sleep", "#!/bin/sh\nexit 0\n")]:
            executable = self.root / name
            executable.write_text(content)
            executable.chmod(0o755)

    def run_script(self, mode):
        subprocess.run(["bash", str(SCRIPT), mode, str(self.archive)],
                       cwd=SCRIPT.parent, env=self.env, check=True, capture_output=True)
        return (self.root / "calls").read_text().splitlines()

    def test_save_retries_only_the_missing_failed_image(self):
        calls = self.run_script("save")
        self.assertEqual(calls.count("pull server:test"), 1)
        self.assertEqual(calls.count("pull db:test"), 2)
        self.assertEqual(calls.count("pull redis:test"), 1)
        self.assertEqual(set(self.archive.read_text().splitlines()),
                         {"server:test", "db:test", "redis:test"})

    def test_load_cached_images_without_registry_pulls(self):
        self.archive.write_text("server:test\ndb:test\nredis:test")
        calls = self.run_script("load")
        self.assertFalse(any(call.startswith("pull ") for call in calls))
        self.assertFalse(self.archive.exists())

    def test_save_reuses_partial_cache_and_pulls_only_missing_tag(self):
        self.archive.write_text("server:test\nredis:test")
        calls = self.run_script("save")
        self.assertNotIn("pull server:test", calls)
        self.assertNotIn("pull redis:test", calls)
        self.assertEqual(calls.count("pull db:test"), 2)
        self.assertEqual(set(self.archive.read_text().splitlines()),
                         {"server:test", "db:test", "redis:test"})

    def test_load_missing_archive_falls_back_to_pinned_tags(self):
        calls = self.run_script("load")
        self.assertIn("pull server:test", calls)
        self.assertIn("pull db:test", calls)
        self.assertIn("pull redis:test", calls)


if __name__ == "__main__":
    unittest.main()
