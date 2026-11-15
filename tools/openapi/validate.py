"""Validate OpenAPI structure, Schema Objects and lossless HTTP captures."""
import argparse
from collections import Counter
from decimal import Decimal, localcontext
import json
from pathlib import Path
import re
import unittest

from jsonschema import Draft202012Validator
from openapi_schema_validator import OAS31Validator
from openapi_spec_validator import OpenAPIV31SpecValidator
import yaml

OAS_DIALECT = "https://spec.openapis.org/oas/3.1/dialect/base"
JSON_SCHEMA_DIALECT = "https://json-schema.org/draft/2020-12/schema"


class ExactSafeLoader(yaml.SafeLoader):
    """Load YAML numbers as Decimal, including exponent-only notation."""


def construct_decimal(loader, node):
    value = loader.construct_scalar(node).replace("_", "")
    return Decimal(value)


ExactSafeLoader.add_constructor("tag:yaml.org,2002:float", construct_decimal)
ExactSafeLoader.add_implicit_resolver(
    "tag:yaml.org,2002:float",
    re.compile(r"^[-+]?(?:[0-9]+(?:_[0-9]+)*(?:\.[0-9]+(?:_[0-9]+)*|\.)?|\.[0-9]+(?:_[0-9]+)*)[eE][-+]?[0-9]+$"),
    list("-+0123456789"),
)


def load_spec(path):
    """Parse JSON/YAML specs without coercing numeric tokens through float."""
    text = path.read_text(encoding="utf-8-sig")
    if path.suffix.lower() == ".json":
        return json.loads(text, parse_float=Decimal)
    return yaml.load(text, Loader=ExactSafeLoader)


def exact_numbers(value):
    if isinstance(value, float):
        return Decimal(str(value))
    if isinstance(value, dict):
        return {key: exact_numbers(item) for key, item in value.items()}
    if isinstance(value, list):
        return [exact_numbers(item) for item in value]
    return value


def schema_roots(spec):
    """Visit OpenAPI schema positions, never example/default/extension payloads."""
    def schema(owner, path):
        if "schema" in owner:
            yield path + "/schema", owner["schema"]

    def content(owner, path):
        for media_type, media in owner.get("content", {}).items():
            label = path + "/content/" + media_type
            yield from schema(media, label)
            for name, encoding in media.get("encoding", {}).items():
                for header, value in encoding.get("headers", {}).items():
                    yield from parameter(value, label + "/encoding/" + name + "/headers/" + header)

    def parameter(owner, path):
        yield from schema(owner, path)
        yield from content(owner, path)

    def response(owner, path):
        yield from content(owner, path)
        for name, header in owner.get("headers", {}).items():
            yield from parameter(header, path + "/headers/" + name)

    def callback(owner, path):
        for expression, item in owner.items():
            if expression != "$ref" and not expression.startswith("x-"):
                yield from path_item(item, path + "/" + expression)

    def path_item(owner, path):
        for index, value in enumerate(owner.get("parameters", [])):
            yield from parameter(value, path + "/parameters/" + str(index))
        for method in ("get", "put", "post", "delete", "options", "head", "patch", "trace"):
            operation = owner.get(method, {})
            label = path + "/" + method
            for index, value in enumerate(operation.get("parameters", [])):
                yield from parameter(value, label + "/parameters/" + str(index))
            yield from content(operation.get("requestBody", {}), label + "/requestBody")
            for status, value in operation.get("responses", {}).items():
                if not str(status).startswith("x-"):
                    yield from response(value, label + "/responses/" + str(status))
            for name, value in operation.get("callbacks", {}).items():
                yield from callback(value, label + "/callbacks/" + name)

    components = spec.get("components", {})
    for name, value in components.get("schemas", {}).items():
        yield "/components/schemas/" + name, value
    visitors = {"parameters": parameter, "headers": parameter, "requestBodies": content,
                "responses": response, "callbacks": callback, "pathItems": path_item}
    for category, visitor in visitors.items():
        for name, value in components.get(category, {}).items():
            yield from visitor(value, "/components/" + category + "/" + name)
    for category in ("paths", "webhooks"):
        for name, value in spec.get(category, {}).items():
            if not name.startswith("x-"):
                yield from path_item(value, "/" + category + "/" + name)


def validate_spec(spec):
    errors = list(OpenAPIV31SpecValidator(spec).iter_errors())
    if errors:
        raise AssertionError("\n".join(str(error) for error in errors))
    dialect = spec.get("jsonSchemaDialect", OAS_DIALECT)
    if dialect not in (OAS_DIALECT, JSON_SCHEMA_DIALECT):
        raise ValueError("Unsupported schema dialect: " + dialect)
    checked = 0
    for path, schema in schema_roots(spec):
        selected = schema.get("$schema", dialect) if isinstance(schema, dict) else dialect
        if selected not in (OAS_DIALECT, JSON_SCHEMA_DIALECT):
            raise ValueError("Unsupported schema dialect at " + path + ": " + selected)
        validator = OAS31Validator if selected == OAS_DIALECT else Draft202012Validator
        try:
            # Metaschema validation recursively checks properties, items, allOf,
            # $defs, etc., while treating examples/default/const as data.
            validator.check_schema(schema)
        except Exception as error:
            raise ValueError("Invalid Schema Object at " + path + ": " + str(error)) from error
        checked += 1
    return checked


def validate_sample(spec, sample):
    path = sample["path"].split("?", 1)[0]
    if path == "/api/manager/reviews":
        pass
    elif path.startswith("/api/manager/applications/"):
        base = "/api/manager/applications/{id}/reviews/{operationId}"
        if "/actions/" in path:
            path = base + "/actions/{actionId}"
        elif path.endswith("/take"):
            path = base + "/take"
        elif path.endswith("/close"):
            path = base + "/close"
        else:
            path = base
    elif "/analyses/" in path:
        path = "/api/applications/{id}/analyses/{operationId}"
    elif path.endswith("/analyses"):
        path = "/api/applications/{id}/analyses"
    elif "/fact-attempts/" in path and path.endswith("/corrections/preview"):
        path = "/api/applications/{id}/fact-attempts/{attemptId}/confirmations/{baseConfirmationId}/corrections/preview"
    elif "/fact-attempts/" in path and path.endswith("/corrections"):
        path = "/api/applications/{id}/fact-attempts/{attemptId}/confirmations/{baseConfirmationId}/corrections"
    elif "/fact-attempts/" in path and "/confirmations/" in path:
        path = "/api/applications/{id}/fact-attempts/{attemptId}/confirmations/{confirmationId}"
    elif "/fact-attempts/" in path and path.endswith("/confirmations"):
        path = "/api/applications/{id}/fact-attempts/{attemptId}/confirmations"
    elif "/fact-attempts/" in path and path.endswith("/advance"):
        path = "/api/applications/{id}/fact-attempts/{attemptId}/advance"
    elif "/fact-attempts/" in path and path.endswith("/answers"):
        path = "/api/applications/{id}/fact-attempts/{attemptId}/answers"
    elif "/fact-attempts/" in path:
        path = "/api/applications/{id}/fact-attempts/{attemptId}"
    elif path.endswith("/fact-attempts"):
        path = "/api/applications/{id}/fact-attempts"
    elif "/ai-extractions/" in path:
        path = "/api/applications/{id}/ai-extractions/{operationId}"
    elif path.endswith("/ai-extractions"):
        path = "/api/applications/{id}/ai-extractions"
    elif "/versions/" in path:
        path = "/api/applications/{id}/versions/{dataVersion}"
    elif path.startswith("/api/applications/"):
        path = "/api/applications/{id}"
    operation = spec["paths"][path][sample["method"]]
    response = operation["responses"][str(sample["status"])]
    if "$ref" in response:
        response = spec["components"]["responses"][response["$ref"].split("/")[-1]]
    assert sample["contentType"].split(";")[0] == "application/json", sample
    raw_body = sample["body"]
    assert isinstance(raw_body, str), "Capture body must be the original HTTP text"
    body = json.loads(raw_body, parse_float=Decimal)
    schema = exact_numbers({
        **response["content"]["application/json"]["schema"],
        "components": spec["components"],
    })
    validator = Draft202012Validator(schema, format_checker=Draft202012Validator.FORMAT_CHECKER)
    with localcontext() as context:
        # Avoid context rounding even for a synthetic response with many digits.
        context.prec = max(28, len(raw_body))
        validator.validate(body)
    if sample["status"] in (201, 202):
        if "actionId" in body:
            expected = ("/api/manager/applications/" + body["applicationId"] + "/reviews/"
                        + body["analysisOperationId"] + "/actions/" + body["actionId"])
        elif "attemptId" in body:
            expected = "/api/applications/" + body["applicationId"] + "/fact-attempts/" + body["attemptId"]
            if "confirmationId" in body:
                expected += "/confirmations/" + body["confirmationId"]
        elif "operationId" in body:
            segment = "/analyses/" if body.get("purpose") == "CREDIT_ANALYSIS" else "/ai-extractions/"
            expected = "/api/applications/" + body["applicationId"] + segment + body["operationId"]
        else:
            expected = "/api/applications/" + body["id"]
        assert sample["location"] == expected


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--spec", type=Path, default=Path("docs/api/openapi.yaml"))
    parser.add_argument("--responses", type=Path, action="append")
    parser.add_argument("--self-test", action="store_true")
    args = parser.parse_args()
    if args.self_test:
        suite = unittest.defaultTestLoader.discover(str(Path(__file__).parent), pattern="test_validate.py")
        result = unittest.TextTestRunner(verbosity=2).run(suite)
        if not result.wasSuccessful():
            raise SystemExit(1)
    spec = load_spec(args.spec)
    checked = validate_spec(spec)
    print(f"OpenAPI 3.1 structure and {checked} Schema Objects: VALID")
    if args.responses is None:
        return
    samples = [sample for path in args.responses
               for sample in json.loads(path.read_text(encoding="utf-8"))]
    assert samples, "No captured HTTP responses"
    counts = Counter()
    operations = Counter()
    for sample in samples:
        validate_sample(spec, sample)
        counts[sample["status"]] += 1
        operations[(sample["method"], "/versions/" in sample["path"], sample["status"])] += 1
    assert {200, 201, 400, 404, 409, 415, 500} <= counts.keys(), counts
    for method, history, statuses in (
            ("post", False, {201, 400, 409, 415, 500}),
            ("put", False, {200, 400, 404, 409, 415, 500}),
            ("get", True, {200, 400, 404})):
        for status in statuses:
            assert operations[(method, history, status)], (method, history, status)
    print(f"Actual HTTP response schemas/format/Location: VALID ({len(samples)} responses; {dict(sorted(counts.items()))})")


if __name__ == "__main__":
    main()
