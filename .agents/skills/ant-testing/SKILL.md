---
name: ant-testing
description: Plan, generate, run, and review Java Web and REST API tests with Ant Framework. Use when translating product requirements or a known regression into tests and CI evidence.
---

# Ant testing

1. Read the requested behavior, relevant source or API contract, existing tests, and project instructions. Map requirements to expected observable outcomes. Include feasible success and rejection cases. Identify missing fixtures, accounts, or assertions in the handoff. Use only authorized local fixtures and test environments.
2. Reuse page objects, components, API services, and data fixtures. In a trusted Maven project, use the packaged Ant CLI to scaffold missing project files or tests. Build on the suite's existing lifecycle. Keep case data synthetic and use expected values from the contract. An HTTP request completing or a click succeeding does not establish the business outcome.
3. Use stable public selectors, independent data, and assertions on outcomes. Use Ant waits and locator alternatives when supported. Keep assertions strong when fixing a failure. Start with a focused suite, then run related tests.
4. Run the packaged CLI with `test <directory> --suite=<TestClass> --json`. Use a CLI and Ant Web dependency from the same build. Capture stdout as the versioned result, keep stderr for diagnostics, and check the process exit code. Inspect case statuses and the Ant dashboard at `run.report` (relative to the tested project). A null run indicates missing runner evidence. Treat zero cases, unexpected aborts or skips, or an unavailable report as gaps. Never claim coverage from generated code alone.
5. Report which requirement each case covers, what ran, failures, and the report locations. Diagnose failures before changing a test or adding retries. Follow the project's authorization for changes to CI or remote repositories.

See [Ant CLI](../../../ant-cli/README.md), [Ant Web](../../../ant-web/README.md), and the [Web/API demo](../../../ant-api/README.md).
