import importlib.util
import json
import unittest
from pathlib import Path
from unittest.mock import patch

spec = importlib.util.spec_from_file_location('release_manifest', Path(__file__).parents[1] / 'release-manifest.py')
module = importlib.util.module_from_spec(spec)
spec.loader.exec_module(module)


class ManifestTest(unittest.TestCase):
    def test_single_service_records_only_selected_digest_and_its_commit(self):
        digest = 'registry.example:15000/platform-resource-service@sha256:' + 'a' * 64
        with patch.object(module.subprocess, 'check_output', side_effect=['b' * 40, json.dumps([digest])]) as run:
            release = module.build_manifest('registry.example:15000', 'git-test', ['resource'])
        self.assertEqual(release['schemaVersion'], 2)
        self.assertEqual(release['images'], {'resource': digest})
        self.assertEqual(release['serviceCommits'], {'resource': 'b' * 40})
        self.assertEqual(run.call_count, 2)

    def test_rejects_unpushed_image(self):
        with patch.object(module.subprocess, 'check_output', side_effect=['b' * 40, 'null']):
            with self.assertRaisesRegex(ValueError, 'pushed digest'):
                module.build_manifest('registry.example', 'git-test', ['identity'])

    def test_rejects_empty_unknown_or_duplicate_selection_before_running_docker(self):
        with patch.object(module.subprocess, 'check_output') as run:
            for services in ([], ['seat'], ['identity', 'identity']):
                with self.subTest(services=services), self.assertRaises(ValueError):
                    module.build_manifest('registry.example', 'git-test', services)
        run.assert_not_called()


if __name__ == '__main__':
    unittest.main()
