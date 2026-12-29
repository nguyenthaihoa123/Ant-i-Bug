---
name: ant-testing
description: Write and verify Python Web and API tests with Ant(i)Bug, pytest, Playwright, and portable Ant reports.
---

# Ant testing for Python

1. Read the repository README and the nearest test and fixture. Identify the behavior to verify and use disposable test data on an authorized environment.
2. Use `ant_api` for a scoped REST client. Model Web screens with `AntPage` and reusable sections with `AntComponent`. Declare elements in order of preference using `element`. Prefer test IDs or accessible labels and reserve XPath for cases that need it.
3. Instantiate pages with `ant_page(PageClass)`. Use condition waits and assertions on observable results. Keep data setup and cleanup scoped to the test.
4. Run the smallest relevant selection with `ant run --json --output artifacts -- -q path/to/test_file.py`. Check the exit code and inspect the JSON for the case and outcome. Extract `artifacts/ant-report.zip` and open `index.html` for the result and failure evidence.
5. Describe the behavior verified, commands run, outcome, and archive path. Keep credentials and sensitive data out of test IDs, logs, screenshots, and reports.
