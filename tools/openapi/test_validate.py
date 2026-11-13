"""CLI regressions use temporary specs/captures, never change the real contract."""
import copy
from decimal import Decimal
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

import yaml
from jsonschema.exceptions import ValidationError
from validate import validate_sample


class ValidatorRegressionTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.spec = yaml.safe_load(Path("docs/api/openapi.yaml").read_text(encoding="utf-8"))
        cls.script = str(Path(__file__).with_name("validate.py"))

    def run_cli(self, spec, responses=None):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "openapi.json"
            path.write_text(json.dumps(spec), encoding="utf-8")
            command = [sys.executable, self.script, "--spec", str(path)]
            if responses is not None:
                capture = Path(directory) / "responses.json"
                capture.write_text(json.dumps(responses), encoding="utf-8")
                command.extend(["--responses", str(capture)])
            return subprocess.run(command, capture_output=True, text=True, timeout=30)

    def assert_invalid_schema(self, mutate):
        spec = copy.deepcopy(self.spec)
        mutate(spec)
        result = self.run_cli(spec)
        self.assertNotEqual(result.returncode, 0, result.stdout)
        self.assertIn("Invalid Schema Object", result.stderr)

    def test_original_specification_passes(self):
        result = self.run_cli(self.spec)
        self.assertEqual(result.returncode, 0, result.stderr)

    def test_invalid_component_request_type_fails_cli(self):
        self.assert_invalid_schema(lambda spec: spec["components"]["schemas"]["CreateApplicationRequest"]
                                   .update(type="nonsense"))

    def test_invalid_nested_component_schema_fails_cli(self):
        self.assert_invalid_schema(lambda spec: spec["components"]["schemas"]["CreateApplicationRequest"]["properties"]
                                   .update(loanPurpose={"allOf": [{"type": 123}]}))

    def test_invalid_inline_request_schema_fails_cli(self):
        self.assert_invalid_schema(lambda spec: spec["paths"]["/api/applications"]["post"]["requestBody"]["content"]
                                   ["application/json"].update(schema={"type": "array", "items": {"type": "invalid"}}))

    def test_invalid_inline_response_schema_fails_cli(self):
        self.assert_invalid_schema(lambda spec: spec["paths"]["/api/applications"]["post"]["responses"]["201"]["content"]
                                   ["application/json"].update(schema={"type": "object", "properties": {"x": {"type": 7}}}))

    def test_example_payloads_are_not_checked_as_schemas(self):
        spec = copy.deepcopy(self.spec)
        payload = {"schema": {"type": "nonsense"}, "properties": {"fake": {"type": 123}},
                   "items": {"type": "nonsense"}}
        spec["components"]["schemas"]["ExampleCarrier"] = {
            "type": "object", "example": payload, "examples": [payload],
            "default": payload, "const": payload,
        }
        result = self.run_cli(spec)
        self.assertEqual(result.returncode, 0, result.stderr)

    def test_lossless_java_capture_and_decimal_validation(self):
        # This file is produced by the SAME Java capture/export helper as HTTP samples.
        good, bad = json.loads(Path("target/precision-regression-samples.json").read_text(encoding="utf-8"))
        self.assertIsInstance(bad["body"], str)
        self.assertEqual(json.loads(bad["body"], parse_float=Decimal)["requestedAmount"],
                         Decimal("300000.000000000001"))
        self.assertEqual(json.loads(good["body"], parse_float=Decimal)["requestedAmount"],
                         Decimal("300000.01"))
        validate_sample(self.spec, good)
        with self.assertRaises(ValidationError):
            validate_sample(self.spec, bad)
        samples = json.loads(Path("target/http-contract-samples.json").read_text(encoding="utf-8"))
        # CLI coverage cannot hide a validation error behind an otherwise valid batch.
        result = self.run_cli(self.spec, samples + [good])
        self.assertEqual(result.returncode, 0, result.stderr)
        result = self.run_cli(self.spec, samples + [bad])
        self.assertNotEqual(result.returncode, 0, result.stdout)
        self.assertIn("multipleOf", result.stderr)


    def test_historical_response_uses_historical_operation_schema(self):
        samples = json.loads(Path("target/http-contract-samples.json").read_text(encoding="utf-8"))
        historical = next(sample for sample in samples if "/versions/" in sample["path"] and sample["status"] == 200)
        spec = copy.deepcopy(self.spec)
        # A deliberately restrictive history schema must be applied only to history.
        spec["paths"]["/api/applications/{id}/versions/{dataVersion}"]["get"]["responses"]["200"]["content"][
            "application/json"]["schema"] = {"type": "object", "required": ["historyOnlyMarker"]}
        with self.assertRaises(ValidationError):
            validate_sample(spec, historical)
        current = next(sample for sample in samples if sample["method"] == "get"
                       and "/versions/" not in sample["path"] and sample["status"] == 200)
        validate_sample(spec, current)

if __name__ == "__main__":
    unittest.main()
