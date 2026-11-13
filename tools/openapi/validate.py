"""Validate OpenAPI 3.1 and optionally actual HTTP responses captured by JUnit."""
import argparse
from collections import Counter
from decimal import Decimal
import json
from pathlib import Path

from jsonschema import Draft202012Validator
from openapi_spec_validator import OpenAPIV31SpecValidator
import yaml


def exact_numbers(value):
    if isinstance(value, float):
        return Decimal(str(value))
    if isinstance(value, dict):
        return {key: exact_numbers(item) for key, item in value.items()}
    if isinstance(value, list):
        return [exact_numbers(item) for item in value]
    return value


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--responses", type=Path)
    args = parser.parse_args()
    spec = yaml.safe_load(Path("docs/api/openapi.yaml").read_text(encoding="utf-8-sig"))
    errors = list(OpenAPIV31SpecValidator(spec).iter_errors())
    if errors:
        raise AssertionError("\n".join(str(error) for error in errors))
    print("OpenAPI 3.1 specification: VALID (openapi-spec-validator 0.7.2)")
    if args.responses is None:
        return
    samples = json.loads(args.responses.read_text(encoding="utf-8"), parse_float=Decimal)
    assert samples, "No captured HTTP responses"
    counts = Counter()
    for sample in samples:
        path = sample["path"]
        if path.startswith("/api/applications/"):
            path = "/api/applications/{id}"
        operation = spec["paths"][path][sample["method"]]
        response = operation["responses"][str(sample["status"])]
        if "$ref" in response:
            response = spec["components"]["responses"][response["$ref"].split("/")[-1]]
        assert sample["contentType"].split(";")[0] == "application/json", sample
        schema = exact_numbers({
            **response["content"]["application/json"]["schema"],
            "components": spec["components"],
        })
        validator = Draft202012Validator(schema, format_checker=Draft202012Validator.FORMAT_CHECKER)
        validator.validate(sample["body"])
        if sample["status"] == 201:
            assert sample["location"] == "/api/applications/" + sample["body"]["id"]
        counts[sample["status"]] += 1
    assert {200, 201, 400, 404, 409, 415, 500} <= counts.keys(), counts
    print(f"Actual HTTP response schemas/format/Location: VALID ({len(samples)} responses; {dict(sorted(counts.items()))})")


if __name__ == "__main__":
    main()
