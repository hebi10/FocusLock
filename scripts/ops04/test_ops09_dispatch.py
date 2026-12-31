"""Exercise the real OPS-09 output and OPS-04 guard with no external requests."""
from contextlib import chdir
import os
from pathlib import Path
import re
import sys
from tempfile import TemporaryDirectory
from unittest import TestCase
from unittest.mock import patch

from test_internal import internal, ROOT

sys.path.insert(0, str(ROOT / "scripts" / "ops09"))
from internal_release_pipeline import Orchestrator


class PipelineInputTests(TestCase):
    def dispatch_inputs(self):
        env = dict(GITHUB_REPOSITORY="hebi10/FocusLock", GITHUB_EVENT_NAME="workflow_dispatch",
                   GITHUB_REF="refs/heads/main", GITHUB_SHA="a" * 40, EXPECTED_MAIN_SHA="a" * 40,
                   GH_TOKEN="offline-fixture", GITHUB_RUN_ID="45563456799", VERSION_CODE="123",
                   GITHUB_STEP_SUMMARY="summary", INTERNAL_RELEASE_APPROVED="true")
        requests = {}
        with TemporaryDirectory() as tmp, chdir(tmp), patch.dict(os.environ, env, clear=True):
            pipe = Orchestrator(env)
            pipe.current_main = pipe.existing_basic_ci = lambda: None

            def dispatch(workflow, inputs):
                requests[workflow] = inputs
                return {"emulator-smoke.yml": 10, "release-build.yml": 45564444444,
                        "play-internal-release.yml": 30}[workflow]

            pipe.dispatch = dispatch
            pipe.wait = lambda *_: None
            pipe.checked_device_qa = lambda _: None
            pipe.find_builder_run_id = lambda _: (45564726965, "play-internal.yml")
            pipe.signed_artifact = lambda _: ("focuslock-signed-release-123", Path("fake.aab"))
            pipe.read_bundle_identity = lambda _: ("123", "0.3.0", "b" * 64)
            pipe.jobs = lambda _: [dict(name=n, status="completed", conclusion="success")
                                   for n in ("verify", "publish")]
            pipe.run()
        submitted = requests["play-internal-release.yml"]
        self.assertEqual(submitted["build_run_id"], "45564726965")
        workflow = (ROOT / ".github/workflows/play-internal-release.yml").read_text()
        for key, field in re.findall(r"^  (\w+): \$\{\{ inputs\.(\w+) \}\}$", workflow, re.M):
            value = submitted[field]
            env[key] = str(value).lower() if isinstance(value, bool) else str(value)
        env["BUILD_WORKFLOW_FILE"] = re.search(r"^  BUILD_WORKFLOW_FILE: (.+)$", workflow, re.M)[1]
        return env

    def test_dispatch_to_guard(self):
        env = self.dispatch_inputs()
        for change in ({}, {"BUILD_RUN_ID": "45564444444"}, {"BUILD_RUN_ID": str(2**63)},
                       {"ARTIFACT_NAME": "other-signed-release-123"}, {"FINAL_RELEASE_APPROVED": "false"}):
            data = {**env, **change}
            run_id = int(data["BUILD_RUN_ID"])
            path = "release-build.yml" if run_id == 45564444444 else "play-internal.yml"
            evidence = [{"object": {"sha": data["GITHUB_SHA"]}},
                        dict(id=run_id, event="workflow_dispatch", status="completed", conclusion="success",
                             path=".github/workflows/" + path, head_branch="main", head_sha=data["GITHUB_SHA"],
                             repository={"full_name": data["GITHUB_REPOSITORY"]}),
                        {"total_count": 1, "artifacts": [dict(name=data["ARTIFACT_NAME"], expired=False,
                                                              size_in_bytes=12345)]}]
            with self.subTest(change=change), patch.dict(os.environ, data, clear=True), \
                    patch.object(internal, "github", side_effect=evidence) as api:
                if change:
                    with self.assertRaises(internal.GateError):
                        internal.guard()
                    self.assertLess(api.call_count, 3)
                else:
                    internal.guard()
                    self.assertEqual(api.call_count, 3)
