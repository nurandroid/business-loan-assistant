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
from validate import load_spec, validate_sample, validate_spec


def json_dumps_exact(value):
    """Serialize Decimal values as JSON number tokens, not strings or floats."""
    if value is None or isinstance(value, (bool, int)):
        return json.dumps(value)
    if isinstance(value, Decimal):
        return str(value)
    if isinstance(value, float):
        return json.dumps(value, allow_nan=False)
    if isinstance(value, str):
        return json.dumps(value)
    if isinstance(value, list):
        return "[" + ",".join(json_dumps_exact(item) for item in value) + "]"
    if isinstance(value, dict):
        return "{" + ",".join(json.dumps(key) + ":" + json_dumps_exact(item)
                               for key, item in value.items()) + "}"
    raise TypeError("Unsupported JSON value: " + type(value).__name__)


class ValidatorRegressionTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.spec = load_spec(Path("docs/api/openapi.yaml"))
        cls.script = str(Path(__file__).with_name("validate.py"))

    def run_cli(self, spec, responses=None):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "openapi.json"
            path.write_text(json_dumps_exact(spec), encoding="utf-8")
            command = [sys.executable, self.script, "--spec", str(path)]
            if responses is not None:
                capture = Path(directory) / "responses.json"
                capture.write_text(json_dumps_exact(responses), encoding="utf-8")
                command.extend(["--responses", str(capture)])
            return subprocess.run(command, capture_output=True, text=True, timeout=30)

    def run_yaml_cli(self, yaml_text):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "openapi.yaml"
            path.write_text(yaml_text, encoding="utf-8")
            return subprocess.run([sys.executable, self.script, "--spec", str(path)],
                                  capture_output=True, text=True, timeout=30)

    def assert_invalid_schema(self, mutate):
        spec = copy.deepcopy(self.spec)
        mutate(spec)
        result = self.run_cli(spec)
        self.assertNotEqual(result.returncode, 0, result.stdout)
        self.assertIn("Invalid Schema Object", result.stderr)

    def test_original_specification_passes(self):
        result = self.run_cli(self.spec)
        self.assertEqual(result.returncode, 0, result.stderr)

    def test_ui_config_is_strict_and_has_only_actual_modes(self):
        for body in ({}, {"aiMode": "demo"}, {"aiMode": "DEMO", "apiKey": "x"}, {"aiMode": None}):
            sample = {"method": "get", "path": "/api/ui/config", "status": 200,
                      "contentType": "application/json", "body": json.dumps(body)}
            with self.subTest(body=body), self.assertRaises(ValidationError):
                validate_sample(self.spec, sample)

    def test_json_and_yaml_numbers_keep_decimal_semantics(self):
        cases = (
            ("openapi.json", '{"multipleOf": 0.000001}', Decimal("0.000001")),
            ("openapi.json", '{"multipleOf": 1e-06}', Decimal("0.000001")),
            ("openapi.json", '{"multipleOf": 0.12345678901234567890123456789}',
             Decimal("0.12345678901234567890123456789")),
            ("openapi.yaml", "multipleOf: 0.000001\n", Decimal("0.000001")),
            ("openapi.yaml", "multipleOf: 1e-06\n", Decimal("0.000001")),
            ("openapi.yaml", "multipleOf: +1e-06\n", Decimal("0.000001")),
            ("openapi.yaml", "multipleOf: -1e-06\n", Decimal("-0.000001")),
            ("openapi.yaml", "multipleOf: 0.12345678901234567890123456789\n",
             Decimal("0.12345678901234567890123456789")),
        )
        for name, text, expected in cases:
            with self.subTest(name=name, text=text), tempfile.TemporaryDirectory() as directory:
                path = Path(directory) / name
                path.write_text(text, encoding="utf-8")
                parsed = load_spec(path)["multipleOf"]
                self.assertIsInstance(parsed, Decimal)
                self.assertEqual(parsed, expected)

        for name, quoted in (("openapi.json", '{"multipleOf": "1e-06"}'),
                             ("openapi.yaml", 'multipleOf: "1e-06"\n')):
            with tempfile.TemporaryDirectory() as directory:
                path = Path(directory) / name
                path.write_text(quoted, encoding="utf-8")
                self.assertEqual(load_spec(path)["multipleOf"], "1e-06")

        numeric_spec = copy.deepcopy(self.spec)
        numeric_spec["components"]["schemas"]["AiExtractionCost"]["properties"][
            "estimatedUsd"]["multipleOf"] = Decimal("1e-06")
        self.assertGreater(validate_spec(numeric_spec), 0)
        string_spec = copy.deepcopy(numeric_spec)
        string_spec["components"]["schemas"]["AiExtractionCost"]["properties"][
            "estimatedUsd"]["multipleOf"] = "1e-06"
        with self.assertRaisesRegex(ValueError, "Invalid Schema Object"):
            validate_spec(string_spec)

    def test_exponent_like_yaml_strings_are_not_numbers_in_cli(self):
        self.assertEqual(yaml.safe_load("1e-06"), "1e-06")
        source = Path("docs/api/openapi.yaml").read_text(encoding="utf-8")
        original_title = "  title: Business Loan Assistant Application Draft API"
        self.assertIn(original_title, source)
        for value in ("+e1", "-e1", "e1"):
            with self.subTest(title=value):
                valid = source.replace(original_title, "  title: " + value, 1)
                result = self.run_yaml_cli(valid)
                self.assertEqual(result.returncode, 0, result.stderr)

                invalid = source.replace("multipleOf: 0.000001", "multipleOf: " + value, 1)
                result = self.run_yaml_cli(invalid)
                self.assertNotEqual(result.returncode, 0, result.stdout)
                self.assertIn("Invalid Schema Object", result.stderr)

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


class BusinessFactsCompatibilityTest(unittest.TestCase):
    def test_actual_sdk_outputs_conform_to_wire_and_accepted_business_contract(self):
        from jsonschema import Draft202012Validator
        from decimal import localcontext
        schema = load_spec(Path("src/main/resources/ai/business-facts-schema-v1.json"))
        Draft202012Validator.check_schema(schema)
        wire_validator = Draft202012Validator(schema)
        spec = load_spec(Path("docs/api/openapi.yaml"))
        contract = Draft202012Validator({"$ref": "#/components/schemas/BusinessFacts",
                                        "components": spec["components"]},
                                       format_checker=Draft202012Validator.FORMAT_CHECKER)
        samples = json.loads(Path("target/business-facts-contract-samples.json").read_text(encoding="utf-8"))
        self.assertGreaterEqual(len(samples), 5)
        for sample in samples:
            wire = json.loads(sample["wire"], parse_float=Decimal)
            facts = json.loads(sample["facts"], parse_float=Decimal)
            with localcontext() as context:
                context.prec = max(28, len(sample["facts"]))
                wire_validator.validate(wire)
                contract.validate(facts)
            # The sole transform restores trusted provenance; no claims/quotes/numbers are lost.
            restored = copy.deepcopy(facts)
            for fact in restored.values():
                for candidate in fact["candidates"]:
                    self.assertEqual(candidate.pop("origin"), "SOURCE_TEXT")
                    self.assertEqual(candidate.pop("dataVersion"), 7)
                    self.assertEqual(candidate.pop("attemptId"), "11111111-1111-4111-8111-111111111111")
                    self.assertIsNone(candidate.pop("round"))
            self.assertEqual(restored, wire)

    def test_scale_duplicates_rejected_by_adapter_also_violate_contract_unique_items(self):
        from jsonschema import Draft202012Validator
        from decimal import localcontext
        wire_validator = Draft202012Validator(load_spec(Path("src/main/resources/ai/business-facts-schema-v1.json")))
        spec = load_spec(Path("docs/api/openapi.yaml"))
        contract = Draft202012Validator({"$ref": "#/components/schemas/BusinessFacts",
                                        "components": spec["components"]})
        samples = json.loads(Path("target/business-facts-rejected-samples.json").read_text(encoding="utf-8"))
        self.assertEqual(len(samples), 5)
        for sample in samples:
            self.assertEqual(sample["error"], "INVALID_RESPONSE")
            facts = json.loads(sample["wire"], parse_float=Decimal)
            # Wire shape is valid; the adapter's additional check must reject numeric duplicates.
            wire_validator.validate(facts)
            claims = facts["monthlyRevenue"]["candidates"]
            self.assertEqual(claims[0]["submittedValue"], Decimal("9007199254740993.01"))
            self.assertEqual(claims[1], claims[2])
            for fact in facts.values():
                for candidate in fact["candidates"]:
                    candidate.update(origin="SOURCE_TEXT", dataVersion=7,
                                     attemptId="11111111-1111-4111-8111-111111111111", round=None)
            with localcontext() as context:
                context.prec = max(28, len(sample["wire"]))
                errors = list(contract.iter_errors(facts))
            self.assertTrue(errors)
            self.assertTrue(all(error.validator == "uniqueItems" and
                                list(error.absolute_path) == ["monthlyRevenue", "candidates"]
                                for error in errors), errors)

    def test_wire_uses_supported_strict_shape_and_rejects_structural_errors(self):
        from jsonschema import Draft202012Validator
        schema = load_spec(Path("src/main/resources/ai/business-facts-schema-v1.json"))
        def walk(node):
            if isinstance(node, dict):
                for unsupported in ("allOf", "if", "then", "else", "uniqueItems"):
                    self.assertNotIn(unsupported, node)
                if node.get("type") == "object":
                    self.assertIs(node["additionalProperties"], False)
                    self.assertEqual(set(node["required"]), set(node["properties"]))
                for item in node.values(): walk(item)
            elif isinstance(node, list):
                for item in node: walk(item)
        walk(schema)
        sample = json.loads(Path("target/business-facts-contract-samples.json").read_text())[0]
        valid = json.loads(sample["wire"])
        validator = Draft202012Validator(schema)
        for name in valid:
            invalid = copy.deepcopy(valid)
            del invalid[name]
            self.assertFalse(validator.is_valid(invalid))
        invalid = copy.deepcopy(valid)
        invalid["monthlyRevenue"]["state"] = "NONE"
        self.assertFalse(validator.is_valid(invalid))
        invalid = copy.deepcopy(valid)
        invalid["repaymentSource"]["period"] = None
        self.assertFalse(validator.is_valid(invalid))


class FactAttemptHttpCompatibilityTest(unittest.TestCase):
    def test_actual_attempt_routes_select_their_own_response_schema(self):
        spec = load_spec(Path("docs/api/openapi.yaml"))
        samples = json.loads(Path("target/http-fact-attempt-samples.json").read_text(encoding="utf-8"))
        for method, suffix, status in (("post", "/fact-attempts", 201),
                                       ("get", "/fact-attempts", 200),
                                       ("get", "/fact-attempts/{attemptId}", 200)):
            path = "/api/applications/{id}" + suffix
            matches = [s for s in samples if s["method"] == method and s["status"] == status
                       and (s["path"].endswith("/fact-attempts") if "{attemptId}" not in suffix
                            else "/fact-attempts/" in s["path"])]
            self.assertTrue(matches)
            for sample in matches:
                validate_sample(spec, sample)
            restricted = copy.deepcopy(spec)
            restricted["paths"][path][method]["responses"][str(status)]["content"]["application/json"]["schema"] = {"const": "wrong-route"}
            with self.assertRaises(ValidationError):
                validate_sample(restricted, matches[0])
        created = next(s for s in samples if s["method"] == "post" and s["status"] == 201
                       and s["path"].endswith("/fact-attempts"))
        bad_location = dict(created, location="/api/applications/wrong")
        with self.assertRaises(AssertionError):
            validate_sample(spec, bad_location)
        missing_field = copy.deepcopy(created)
        payload = json.loads(created["body"])
        del payload["facts"]
        missing_field["body"] = json.dumps(payload)
        with self.assertRaises(ValidationError):
            validate_sample(spec, missing_field)


class FactConfirmationCompatibilityTest(unittest.TestCase):
    def test_actual_confirmation_routes_and_location_select_snapshot_schema(self):
        spec = load_spec(Path("docs/api/openapi.yaml"))
        samples = json.loads(Path("target/http-fact-confirmation-samples.json").read_text(encoding="utf-8"))
        for method, status, suffix in (("post", 201, ""), ("get", 200, "/{confirmationId}")):
            matches = [s for s in samples if s["method"] == method and s["status"] == status
                       and (s["path"].endswith("/confirmations") if method == "post"
                            else "/confirmations/" in s["path"])]
            self.assertTrue(matches)
            for sample in matches:
                validate_sample(spec, sample)
            restricted = copy.deepcopy(spec)
            path = "/api/applications/{id}/fact-attempts/{attemptId}/confirmations" + suffix
            restricted["paths"][path][method]["responses"][str(status)]["content"]["application/json"]["schema"] = {"const": "wrong-route"}
            with self.assertRaises(ValidationError):
                validate_sample(restricted, matches[0])
            if method == "post":
                bad = copy.deepcopy(matches[0])
                bad["location"] = bad["location"].split("/confirmations/")[0]
                with self.assertRaises(AssertionError):
                    validate_sample(spec, bad)


class FactDialogueCompatibilityTest(unittest.TestCase):
    def test_actual_advance_and_answer_routes_select_action_schemas(self):
        spec = load_spec(Path("docs/api/openapi.yaml"))
        samples = json.loads(Path("target/http-fact-dialogue-samples.json").read_text(encoding="utf-8"))
        for action in ("advance", "answers"):
            matches = [s for s in samples if s["method"] == "post" and s["status"] == 201
                       and s["path"].endswith("/" + action)]
            self.assertTrue(matches)
            for sample in matches:
                validate_sample(spec, sample)
            restricted = copy.deepcopy(spec)
            path = "/api/applications/{id}/fact-attempts/{attemptId}/" + action
            restricted["paths"][path]["post"]["responses"]["201"]["content"]["application/json"]["schema"] = {"const": "wrong-route"}
            with self.assertRaises(ValidationError):
                validate_sample(restricted, matches[0])

    def test_sdk_wire_envelope_and_public_result(self):
        from jsonschema import Draft202012Validator
        from decimal import localcontext
        wire = Draft202012Validator(load_spec(Path("src/main/resources/ai/fact-dialogue-schema-v1.json")))
        spec = load_spec(Path("docs/api/openapi.yaml"))
        public = Draft202012Validator({"$ref": "#/components/schemas/FactModelResult", "components": spec["components"]})
        samples = json.loads(Path("target/fact-dialogue-samples.json").read_text())
        self.assertTrue(samples)
        for sample in samples:
            with localcontext() as ctx:
                ctx.prec = max(28,len(sample["wire"]),len(sample["public"]))
                wire.validate(json.loads(sample["wire"],parse_float=Decimal))
                public.validate(json.loads(sample["public"],parse_float=Decimal))

    def test_overflow_wire_is_not_a_public_result(self):
        from jsonschema import Draft202012Validator
        value = json.loads(Path("target/fact-dialogue-overflow.json").read_text(), parse_float=Decimal)
        Draft202012Validator(load_spec(Path("src/main/resources/ai/fact-dialogue-schema-v1.json"))).validate(value)
        self.assertEqual(value, {"capacityExceeded": True, "result": None})

class CreditAnalysisCompatibilityTest(unittest.TestCase):
    def test_analysis_routes_locations_and_saved_plan_schema(self):
        spec = load_spec(Path('docs/api/openapi.yaml'))
        samples = json.loads(Path('target/http-analysis-samples.json').read_text(encoding='utf-8'))
        selected = [s for s in samples if '/analyses' in s['path'] or s['path'] == '/api/loan-product']
        self.assertTrue(selected)
        self.assertTrue(any(s['status'] == 202 for s in selected))
        for sample in selected:
            validate_sample(spec, sample)
        terminal = next(s for s in selected if s['status'] == 201 and '/analyses' in s['path'])
        bad = dict(terminal)
        body = json.loads(bad['body'])
        del body['repaymentPlan']
        bad['body'] = json.dumps(body)
        with self.assertRaises(Exception):
            validate_sample(spec, bad)
        bad = dict(terminal)
        bad['location'] = '/api/applications/wrong/analyses/wrong'
        with self.assertRaises(AssertionError):
            validate_sample(spec, bad)

    def test_analysis_wire_schema_and_thirteen_references(self):
        from jsonschema import Draft202012Validator
        schema = load_spec(Path('src/main/resources/ai/credit-analysis-schema-v1.json'))
        Draft202012Validator.check_schema(schema)
        validator = Draft202012Validator(schema)
        fixtures = json.loads(Path('src/main/resources/ai/credit-analysis-demo-v1.json').read_text(encoding='utf-8'))
        for fixture in fixtures:
            validator.validate(fixture['wire'])
        refs = schema['properties']['report']['anyOf'][0]['properties']['riskFactors']['items']['properties']['inputRefs']
        self.assertEqual(len(refs['items']['enum']), 13)
        self.assertTrue(refs['uniqueItems'])


class ManagerReviewCompatibilityTest(unittest.TestCase):
    def test_manager_routes_strict_materials_actions_and_locations(self):
        spec = load_spec(Path('docs/api/openapi.yaml'))
        samples = json.loads(Path('target/http-manager-review-samples.json').read_text(encoding='utf-8'))
        selected = [s for s in samples if s['path'].startswith('/api/manager/')]
        self.assertTrue(selected)
        self.assertTrue(any('?' in s['path'] for s in selected))
        for sample in selected:
            validate_sample(spec, sample)
        action = next(s for s in selected if s['status'] == 201)
        bad = dict(action, location='/api/manager/wrong')
        with self.assertRaises(AssertionError):
            validate_sample(spec, bad)
        for mutation in ('missing', 'extra', 'transition'):
            value = json.loads(action['body'])
            if mutation == 'missing':
                del value['confirmationId']
            elif mutation == 'extra':
                value['clientActor'] = 'untrusted'
            else:
                value['toStatus'] = 'NEW'
            with self.assertRaises(ValidationError):
                validate_sample(spec, dict(action, body=json.dumps(value)))
        materials = next(s for s in selected if s['status'] == 200
                         and isinstance(json.loads(s['body']), dict) and 'analysis' in json.loads(s['body']))
        value = json.loads(materials['body'])
        del value['attempt']
        with self.assertRaises(ValidationError):
            validate_sample(spec, dict(materials, body=json.dumps(value)))
