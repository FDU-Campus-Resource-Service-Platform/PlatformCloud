import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import patch

import monolith
from monolith_cases import check_receipts


class MonolithTests(unittest.TestCase):
    def test_child_processes_do_not_inherit_deployment_or_proxy_settings(self):
        confidential = {'SPRING_DATASOURCE_URL': 'shared', 'SPRING_FLYWAY_URL': 'shared',
                        'JAVA_TOOL_OPTIONS': 'external', 'IDENTITY_BOOTSTRAP_TOKEN': 'secret',
                        'MYSQL_HOST': 'shared', 'HTTPS_PROXY': 'proxy', 'API_PROXY_TARGET': 'external'}
        with patch.dict(os.environ, confidential):
            env = monolith.environment()
        self.assertFalse(confidential.keys() & env.keys())
        self.assertEqual(env['TZ'], 'Asia/Shanghai')

    def test_missing_artifacts_fail_before_creating_a_database_and_replace_stale_result(self):
        with tempfile.TemporaryDirectory() as folder:
            output = Path(folder) / 'test.json'
            output.write_text('{"passed":true}', encoding='utf-8')
            result = subprocess.run([sys.executable, '-B', str(monolith.HERE / 'monolith.py'),
                                     '--view', folder, '--jar', str(Path(folder) / 'missing.jar'),
                                     '--report', str(output)], capture_output=True, text=True, timeout=10)
            self.assertEqual(result.returncode, 1)
            report = json.loads(output.read_text(encoding='utf-8'))
            self.assertFalse(report['passed'])
            self.assertEqual(report['stage'], 'inputs')
            self.assertEqual(report['error'], 'build-required')

    def test_equal_counts_do_not_hide_released_wrong_booking_or_duplicate_receipt(self):
        good = 'a\tCONFIRMED\t1\nb\tCONFLICT\t0'
        self.assertEqual(check_receipts(good, {'a'}, {'b'}), 2)
        for invalid in ['a\tCONFIRMED\t0\nb\tCONFLICT\t1', 'b\tCONFIRMED\t1\na\tCONFLICT\t0',
                        good + '\na\tCONFIRMED\t1', 'a\tCONFIRMED\t1', good.replace('a', 'x')]:
            with self.subTest(rows=invalid), self.assertRaisesRegex(RuntimeError, 'receipt-ownership'):
                check_receipts(invalid, {'a'}, {'b'})
