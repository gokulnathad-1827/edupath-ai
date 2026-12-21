import unittest

from app.main import parse_cors_origins


class TestCorsConfig(unittest.TestCase):
    def test_explicit_origins_trimmed_and_empty_removed(self):
        result = parse_cors_origins(" http://localhost:5173 , , http://127.0.0.1:5173 , ")
        self.assertEqual(result, ["http://localhost:5173", "http://127.0.0.1:5173"])

    def test_wildcard_origin_raises_value_error(self):
        with self.assertRaisesRegex(ValueError, "Wildcard CORS origin"):
            parse_cors_origins("*")

    def test_wildcard_among_explicit_origins_raises_value_error(self):
        with self.assertRaisesRegex(ValueError, "Wildcard CORS origin"):
            parse_cors_origins("http://localhost:5173, *")


if __name__ == "__main__":
    unittest.main()
