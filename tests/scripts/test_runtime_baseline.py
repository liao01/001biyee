"""运行时基线脚本的离线测试：不启动后端或数据库。"""

import unittest

from scripts.measure_runtime_baseline import endpoints, format_table, parse_prometheus, percentile, summarize

DEMO = {"itineraries": {"in_progress": "11", "completed": "22", "planned": "33"}}


class StatisticsTests(unittest.TestCase):
    def test_percentile_uses_nearest_rank(self):
        samples = [float(value) for value in range(1, 101)]
        self.assertEqual(50.0, percentile(samples, 0.50))
        self.assertEqual(95.0, percentile(samples, 0.95))
        self.assertEqual(100.0, percentile(samples, 0.99 + 0.01))
        self.assertEqual(7.0, percentile([7.0], 0.95))
        self.assertEqual(0.0, percentile([], 0.95))

    def test_summary_counts_errors_in_the_rate(self):
        summary = summarize("x", [10.0, 20.0, 30.0], errors=1, elapsed_s=2.0)
        self.assertEqual(4, summary["requests"])
        self.assertEqual(0.25, summary["error_rate"])
        self.assertEqual(2.0, summary["throughput_rps"])
        self.assertEqual(30.0, summary["max_ms"])


class PrometheusTests(unittest.TestCase):
    def test_heap_is_summed_across_pools_and_unknown_metrics_are_ignored(self):
        text = "\n".join([
            "# HELP jvm_memory_used_bytes The amount of used memory",
            'jvm_memory_used_bytes{application="business",area="heap",id="G1 Eden Space"} 1.0E7',
            'jvm_memory_used_bytes{application="business",area="heap",id="G1 Old Gen"} 5.0E6',
            'jvm_memory_used_bytes{application="business",area="nonheap",id="Metaspace"} 3.0E6',
            'jvm_threads_live_threads{application="business"} 42.0',
            'hikaricp_connections_active{pool="HikariPool-1"} 2.0',
            'hikaricp_connections_max{pool="HikariPool-1"} 10.0',
            'hikaricp_connections_pending{pool="HikariPool-1"} NaN',
            'http_server_requests_seconds_count{uri="/x"} 9.0',
        ])
        self.assertEqual({"heap_used_bytes": 1.5e7, "nonheap_used_bytes": 3e6, "live_threads": 42.0,
                          "db_connections_active": 2.0, "db_connections_max": 10.0}, parse_prometheus(text))


class EndpointTests(unittest.TestCase):
    def test_measured_paths_cover_reads_and_one_write_with_fresh_commands(self):
        items = endpoints(DEMO, lambda: "2026-12-13T02:00:00Z")
        self.assertIn("/web/itineraries/shared", [item.path for item in items])
        writes = [item for item in items if item.method != "GET"]
        self.assertEqual(1, len(writes))
        first, second = writes[0].body_factory(), writes[0].body_factory()
        self.assertNotEqual(first["commandId"], second["commandId"])
        self.assertEqual("2026-12-13T02:00:00Z", first["visitedAt"])
        self.assertTrue(all(item.path.startswith("/web/") for item in items))

    def test_table_has_one_row_per_endpoint(self):
        table = format_table([summarize("a", [1.0], 0, 1.0), summarize("b", [2.0], 0, 1.0)])
        self.assertEqual(4, len(table.splitlines()))


if __name__ == "__main__":
    unittest.main()
