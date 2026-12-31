import unittest
from verify_instrumentation import result

NAME = "com.haebi.focuslock.FocusPersistenceQaTest#storedRewardSurvivesDatabaseReopenAndIsNotDuplicated"
FIELDS = ("INSTRUMENTATION_STATUS: class=" + NAME.split("#")[0] +
          "\nINSTRUMENTATION_STATUS: test=" + NAME.split("#")[1] + "\n")
START = FIELDS + "INSTRUMENTATION_STATUS_CODE: 1\n"
END = FIELDS + "INSTRUMENTATION_STATUS_CODE: 0\n"
SUCCESS = START + END + "OK (1 test)\n\nINSTRUMENTATION_CODE: -1\n"


class InstrumentationTests(unittest.TestCase):
    def test_exact_case(self):
        self.assertEqual(result(NAME, SUCCESS), "pass")
        self.assertEqual(result(NAME, SUCCESS.replace("\n", "\r\n")), "pass")

    def test_count_identity_and_exit_evidence(self):
        samples = [(SUCCESS.replace("1 test", "0 tests"), "zero tests"),
                   (SUCCESS.replace("1 test", "2 tests"), "duplicate tests"),
                   (START + END + SUCCESS, "duplicate tests"),
                   (SUCCESS.replace(FIELDS, ""), "missing method"),
                   (SUCCESS.replace("storedReward", "other"), "wrong method"),
                   (SUCCESS.replace("CODE: 0", "CODE: -3"), "skipped or assumption failed"),
                   (SUCCESS + "Process crashed.", "abnormal exit"),
                   (SUCCESS.split("INSTRUMENTATION_CODE:")[0], "missing or invalid final result")]
        for text, expected in samples:
            with self.subTest(expected=expected):
                self.assertEqual(result(NAME, text), expected)
        self.assertEqual(result(NAME, SUCCESS, 1), "abnormal exit")
