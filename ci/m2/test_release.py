import io
import json
import urllib.error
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
    @patch('release.view_route')
    def test_only_patch_changed_view_nodes_and_confirm(self, route):
        def page(address):
            return {'name': 'dev-platform-view', 'uris': ['/', '/index.html', '/assets/*', '/classroom.jpg'],
                    'upstream': {'nodes': {address + ':80': 1}}}
        route.side_effect = [page('platform-view'), None, page('172.30.0.15'), page('172.30.0.15')]
        release.sync_view('172.30.0.15')
        release.sync_view('172.30.0.15')
        self.assertEqual([c.args for c in route.call_args_list], [(), ({'172.30.0.15:80': 1},), (), ()])
        route.side_effect = [page('platform-view'), None, page('platform-view')]
        with self.assertRaisesRegex(RuntimeError, '未生效'):
            release.sync_view('172.30.0.15')
        route.side_effect = [{**page('platform-view'), 'name': 'another-route'}]
        with self.assertRaisesRegex(RuntimeError, '停止'):
            release.sync_view('172.30.0.15')

    @patch('release.read_asset')
    def test_reject_html_fallback_for_missing_css(self, read):
        index = b'<script src="/assets/app.js"></script><link href="/assets/app.css">'
        read.side_effect = [('text/html', index), ('application/javascript', b'js'), ('text/html', index)]
        with self.assertRaisesRegex(ValueError, 'app.css'):
            release.view_assets('172.30.0.15')

    @patch('release.output', return_value='[{"NetworkSettings":{"Networks":{"platformcloud-dev_app":{"IPAddress":"172.30.0.15"}}}}]')
    @patch('release.view_assets', return_value={'/': ('text/html', b'index')})
    @patch('release.sync_view')
    @patch('release.time.sleep')
    @patch('release.urllib.request.urlopen')
    @patch('release.read_asset')
    def test_intermittent_gateway_failure_resets_success_count(self, read, urlopen, sleep, sync, assets, output):
        def unauthorized(*args, **kwargs):
            raise urllib.error.HTTPError('url', 401, '', {}, io.BytesIO(b'{"code":1211}'))
        urlopen.side_effect = unauthorized
        good = assets.return_value['/']
        read.side_effect = [good] * 9 + [OSError('502')] + [good] * 10
        release.check_gateway()
        sync.assert_called_once_with('172.30.0.15')
        self.assertEqual(read.call_count, 20)
        read.side_effect = [good, ('text/html', b'old')] * 15
        with self.assertRaisesRegex(RuntimeError, '未通过'):
            release.check_gateway()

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
