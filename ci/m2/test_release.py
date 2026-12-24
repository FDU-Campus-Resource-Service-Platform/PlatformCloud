import json
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

import release


def manifest(revision):
    services = {
        key: {'commit': revision * 40, 'image': f'registry/{name}@sha256:' + revision * 64}
        for key, name in release.SERVICES.items()
    }
    return {'environment': 'dev', 'services': services}


class ReleaseTests(unittest.TestCase):
    def test_only_two_digest_pinned_dev_images(self):
        for field, value in [('environment', 'prod'), ('services', {})]:
            with self.assertRaises(ValueError):
                release.validate({**manifest('a'), field: value}, 'registry')
        for image in ['registry/platform-view:latest', 'registry/platform-seat-service@sha256:' + 'a' * 64,
                      'other/platform-view@sha256:' + 'a' * 64]:
            incoming = manifest('a')
            incoming['services']['view']['image'] = image
            with self.assertRaises(ValueError):
                release.validate(incoming, 'registry')

    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name)
        for key in ['HERE', 'RUNTIME']:
            override = patch.object(release, key, self.root)
            override.start()
            self.addCleanup(override.stop)
        self.previous = manifest('a')
        release.save(self.root / 'm2-current.json', self.previous)

    @patch('release.compose')
    @patch('release.running')
    @patch('release.activate')
    def test_failed_health_check_restores_both_images(self, activate, running, compose):
        running.return_value = self.previous['services']
        activate.side_effect = [RuntimeError('health'), None]
        incoming = manifest('b')
        with self.assertRaisesRegex(RuntimeError, 'health'):
            release.deploy(incoming, 'registry')
        self.assertEqual([item.args[0] for item in activate.call_args_list], [incoming, self.previous])
        self.assertEqual(json.loads((self.root / 'm2-current.json').read_text()), self.previous)
        self.assertFalse((self.root / 'deployed.json').exists())

    @patch('release.compose')
    @patch('release.running')
    @patch('release.activate')
    def test_repeat_does_not_overwrite_rollback_target(self, activate, running, compose):
        incoming = manifest('b')
        running.side_effect = [self.previous['services'], incoming['services']]
        release.deploy(incoming, 'registry')
        release.deploy(incoming, 'registry')
        self.assertEqual(json.loads((self.root / 'm2-previous.json').read_text()), self.previous)
        self.assertEqual(json.loads((self.root / 'm2-current.json').read_text()), incoming)
