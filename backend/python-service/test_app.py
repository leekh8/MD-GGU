"""app.py 입력 검증과 CORS 검사. `python -m unittest` 로 돈다(Flask 필요)."""
import os
import unittest
from unittest import mock

import app as app_module


class GenerateNicknameTest(unittest.TestCase):
    def setUp(self):
        self.client = app_module.app.test_client()

    def test_markov_returns_nickname(self):
        r = self.client.get('/generate_nickname?method=markov_chain&num_chars=8')
        self.assertEqual(r.status_code, 200)
        self.assertTrue(r.get_json()['nickname'])

    def test_rejects_bad_num_chars(self):
        for value in ('abc', '0', '21', '100000000'):
            r = self.client.get(f'/generate_nickname?method=markov_chain&num_chars={value}')
            self.assertEqual(r.status_code, 400, value)

    def test_rejects_unknown_method_and_long_seed(self):
        self.assertEqual(self.client.get('/generate_nickname?method=evil').status_code, 400)
        r = self.client.get('/generate_nickname?method=markov_chain&seed_text=' + 'a' * 11)
        self.assertEqual(r.status_code, 400)

    def test_deep_learning_unavailable_does_not_leak_details(self):
        # CI 에는 TensorFlow 가 없어서 이 방식은 503 이어야 한다
        r = self.client.get('/generate_nickname?method=deep_learning&num_chars=8')
        if r.status_code == 200:
            self.skipTest('deep_learning is available in this environment')
        self.assertEqual(r.status_code, 503)
        body = r.get_json()
        self.assertEqual(body['error'], 'deep_learning method is unavailable')
        health = self.client.get('/health').get_json()
        self.assertNotIn(':', health.get('deep_learning_error', ''))

    def test_cors_only_for_allowed_origins(self):
        with mock.patch.dict(os.environ, {'ALLOWED_ORIGINS': 'https://front.example.com, *'}):
            ok = self.client.get('/health', headers={'Origin': 'https://front.example.com'})
            other = self.client.get('/health', headers={'Origin': 'https://evil.example.com'})
        self.assertEqual(ok.headers.get('Access-Control-Allow-Origin'), 'https://front.example.com')
        self.assertIsNone(other.headers.get('Access-Control-Allow-Origin'))
        self.assertEqual(ok.headers.get('X-Content-Type-Options'), 'nosniff')

    def test_no_cors_without_setting(self):
        with mock.patch.dict(os.environ, {}, clear=False):
            os.environ.pop('ALLOWED_ORIGINS', None)
            r = self.client.get('/health', headers={'Origin': 'https://front.example.com'})
        self.assertIsNone(r.headers.get('Access-Control-Allow-Origin'))


if __name__ == '__main__':
    unittest.main()
