"""Prove that the photo benchmark's scores stay separate, so one good number can't hide a bad one."""

import importlib.util
import json
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[2]
spec = importlib.util.spec_from_file_location("photo_benchmark", ROOT / "scripts/photo_benchmark.py")
benchmark = importlib.util.module_from_spec(spec)
spec.loader.exec_module(benchmark)

KEY = {"photos": 12, "unavailable": [12], "questions": [
    {"id": "Q1", "answers": ["$4.10"], "evidence": [[3]]},
    {"id": "Q2", "answers": ["B27", "Gate B27"], "evidence": [[5], [2, 5]]},
    {"id": "Q3", "answers": ["3"], "evidence": [[1, 7, 9]]},
    {"id": "Q4", "answers": [], "evidence": [[]]},
]}
GOOD = "Q1 | $4.10 | photos: 3\nQ2 | Gate B27 | photos: 2, 5\nQ3 | 3 | photos: 1, 7, 9\nQ4 | NOT FOUND | photos: none"


def score(*changes):
    text = GOOD
    for old, new in changes:
        assert old in text
        text = text.replace(old, new)
    return benchmark.score(KEY, text)


class PhotoBenchmarkTest(unittest.TestCase):
    def test_a_full_reply_is_complete(self):
        self.assertTrue(benchmark.complete(score()))

    def test_right_answer_from_the_wrong_photo_is_not_trusted(self):
        result = score(("photos: 3", "photos: 4"))
        self.assertEqual((3, 2, 2), (result["right_answers"], result["exact_evidence"], result["both_right"]))
        self.assertFalse(benchmark.complete(result))

    def test_extra_photos_are_not_exact_evidence(self):
        self.assertEqual(2, score(("photos: 3", "photos: 1 to 12"))["exact_evidence"])

    def test_partial_coverage_is_counted(self):
        result = score(("photos: 1, 7, 9", "photos: 1, 9"))
        self.assertEqual((3, 5, 6), (result["right_answers"], result["photos_cited"], result["photos_needed"]))

    def test_an_invented_answer_and_a_false_not_found_are_different(self):
        invented = score(("Q4 | NOT FOUND | photos: none", "Q4 | $9.99 | photos: 8"))
        self.assertEqual((1, 0, 0), (invented["invented_answers"], invented["correct_abstentions"], invented["false_abstentions"]))
        gave_up = score(("Q1 | $4.10 | photos: 3", "Q1 | NOT FOUND | photos: none"))
        self.assertEqual((0, 1, 1), (gave_up["invented_answers"], gave_up["correct_abstentions"], gave_up["false_abstentions"]))

    def test_not_found_with_a_photo_is_not_a_clean_abstention(self):
        self.assertEqual(0, score(("NOT FOUND | photos: none", "NOT FOUND | photos: 12"))["correct_abstentions"])

    def test_missing_or_conflicting_lines_never_count(self):
        self.assertEqual(4, benchmark.score(KEY, "I could not do that.")["no_clear_line"])
        twice = benchmark.score(KEY, GOOD + "\nQ1 | $5.00 | photos: 3")
        self.assertEqual((2, 1), (twice["right_answers"], twice["no_clear_line"]))

    def test_common_layouts_are_read(self):
        text = "- **Q1** | **4.10** | photos: #3\n| Q2 | B27 | photo 5 |\nQ3 | 3. | Photos: 1, 7 and 9.\nQ4 | Not found | none"
        self.assertTrue(benchmark.complete(benchmark.score(KEY, text)))
        self.assertEqual({3, 4, 5, 9}, benchmark.photo_numbers("3-5, 9"))
        self.assertIsNone(benchmark.photo_numbers("the third one"))

    def test_handling_is_checked_apart_from_the_reply(self):
        counts = {"picked": 16, "repeated": 1, "refused": 1, "too_large": 1, "could_not_open": 1, "copied": 12,
                  "removed_after_block": 0, "read_in_detail": 11, "reported_missing": [12], "most_requests_at_once": 1,
                  "answered": True, "saved_and_reopened": True}
        self.assertEqual([], benchmark.pipeline_problems({"counts": counts}, KEY))
        for change in ({"copied": 11}, {"reported_missing": []}, {"read_in_detail": 10}, {"most_requests_at_once": 2},
                       {"saved_and_reopened": False}):
            self.assertTrue(benchmark.pipeline_problems({"counts": counts | change}, KEY), change)
        # A real service never says which photos it read. That stays unknown, not a failure and not a pass.
        self.assertEqual([], benchmark.pipeline_problems({"counts": counts | {"read_in_detail": None}}, KEY))

    def test_every_committed_set_can_be_answered(self):
        keys = json.loads(benchmark.KEY.read_text(encoding="utf-8"))
        self.assertEqual(benchmark.SETS, list(keys))
        for name, key in keys.items():
            self.assertEqual(int(name.split("-")[0]), key["photos"])
            lines = [f"{q['id']} | {q['answers'][0]} | photos: {', '.join(map(str, q['evidence'][0]))}" if q["answers"]
                     else f"{q['id']} | NOT FOUND | photos: none" for q in key["questions"]]
            self.assertTrue(benchmark.complete(benchmark.score(key, "\n".join(lines))), name)
            for question in key["questions"]:
                self.assertFalse({n for photos in question["evidence"] for n in photos} & set(key["unavailable"]), name)


if __name__ == "__main__":
    unittest.main()
