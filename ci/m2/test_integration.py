import unittest
from uuid import uuid4

import integration


class IntegrationEvidenceTests(unittest.TestCase):
    def setUp(self):
        self.target = str(uuid4())
        self.events = [
            {'id': idx, 'targetId': self.target, 'moduleCode': 'M2', 'targetType': 'CLASSROOM_APPLICATION',
             'requestId': self.target + ':' + status, 'actionCode': action, 'detail': {'status': status},
             'outcome': 'SUCCESS'}
            for idx, (action, status) in enumerate(integration.EXPECTED['web'])
        ]

    def test_audit_order_is_publication_order(self):
        expected = integration.EXPECTED['web']
        integration.verify_events(self.target, self.events[::-1], expected)
        for rows in [self.events[1:], self.events + self.events[-1:],
                     self.events[:-1] + [{**self.events[-1], 'id': -1}]]:
            with self.assertRaisesRegex(ValueError, 'sequence'):
                integration.verify_events(self.target, rows, expected)

    def test_foreign_target_wrong_receipt_and_sensitive_detail_fail(self):
        for change in [{'targetId': str(uuid4())}, {'requestId': 'wrong'},
                       {'detail': {'status': 'CANCELLED', 'purpose': 'private'}}]:
            events = self.events[:-1] + [{**self.events[-1], **change}]
            with self.assertRaisesRegex(ValueError, 'fields'):
                integration.verify_events(self.target, events, integration.EXPECTED['web'])

    def test_missing_or_reused_application_and_cleanup_errors_fail(self):
        cases = {key: {'id': str(uuid4())} for key in integration.EXPECTED}
        report = {'cases': cases, 'checks': [f'IT-{i:02d}' for i in range(1, 11) if i != 8],
                  'notifications': 25, 'cleanup': []}
        integration.check_cases(report)
        for change in [{'checks': []}, {'cleanup': ['web']}, {'notifications': 24},
                       {'cases': {**cases, 'web': cases['conflict']}}, {'cases': {}}]:
            with self.assertRaises(ValueError):
                integration.check_cases({**report, **change})
