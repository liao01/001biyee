import importlib.util
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
spec = importlib.util.spec_from_file_location("http_redirect", ROOT / "deploy/nginx/http_redirect.py")
module = importlib.util.module_from_spec(spec)
spec.loader.exec_module(module)


class HttpRedirectTests(unittest.TestCase):
    def test_sites_redirect_while_api_stays_on_http(self):
        routes = (ROOT / "deploy/nginx/lyw-locations.conf.inc").read_text(encoding="utf-8")
        result = module.redirect(routes, "192.0.2.1")
        self.assertIn("location /travel/ { return 301 https://192.0.2.1$request_uri; }", result)
        self.assertIn("location /travel-admin/ { return 301 https://192.0.2.1$request_uri; }", result)
        self.assertNotIn("lyw-frontend", result)
        self.assertEqual(routes[routes.index("location /business/"):], result[result.index("location /business/"):])
        self.assertEqual(result, module.redirect(result, "192.0.2.1"))

    def test_unexpected_configuration_is_refused(self):
        with self.assertRaises(SystemExit):
            module.redirect("# BEGIN LYW ROUTES\n# END LYW ROUTES\n")


if __name__ == "__main__":
    unittest.main()
