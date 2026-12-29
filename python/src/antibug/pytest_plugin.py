import logging
from base64 import b64decode, b64encode
from collections.abc import Iterator
from pathlib import Path

import pytest
from playwright.sync_api import Error, sync_playwright

from .api import AntAPI
from .report import Case, Report
from .web import AntPage

_CAPTURE = pytest.StashKey()
_LOG = logging.getLogger("antibug")


def pytest_addoption(parser):
    group = parser.getgroup("Ant")
    group.addoption("--ant-output", help="Directory for ant-report.zip")
    group.addoption("--ant-base-url", help="Shared base URL for the Ant API fixture")
    group.addoption("--ant-timeout", type=float, default=5.0, help="Action budget in seconds")
    group.addoption("--ant-capture-step", action="store_true", help="Capture successful element steps")
    group.addoption("--ant-capture-success", action="store_true", help="Capture passing browser cases")
    group.addoption("--ant-no-capture-failure", action="store_true", help="Disable failure screenshots")


def pytest_configure(config):
    output = config.getoption("ant_output")
    timeout = config.getoption("ant_timeout")
    if not 0 < timeout <= 3600:
        raise pytest.UsageError("--ant-timeout must be between 0 and 3600 seconds")
    if output and getattr(config.option, "dist", None) == "each" and getattr(config.option, "numprocesses", None):
        raise pytest.UsageError("Ant reports require each test to run once. Use --dist load with -n.")
    if output and not hasattr(config, "workerinput"):
        config.pluginmanager.register(_ReportWriter(Report(Path(output))))


@pytest.hookimpl(hookwrapper=True)
def pytest_runtest_makereport(item, call):
    outcome = yield
    if not item.config.getoption("ant_output"):
        return
    report = outcome.get_result()
    capture_state = item.stash.get(_CAPTURE, None)
    worker = getattr(item.config, "workerinput", {}).get("workerid", "")
    captures = []
    if capture_state:
        capture, pending = capture_state
        if report.failed and not item.config.getoption("ant_no_capture_failure"):
            capture(f"Failure ({report.when})")
        elif report.when == "call" and report.passed and item.config.getoption("ant_capture_success"):
            capture("Passed")
        captures = [(label, b64encode(image).decode("ascii") if worker else image) for label, image in pending]
        pending.clear()
    report.ant_case = {
        "name": item.name,
        "platform": "CHROMIUM" if capture_state else "PYTHON",
        "error_type": call.excinfo.typename if report.failed and call.excinfo else "",
        "worker": worker,
        "captures": captures,
    }


class _ReportWriter:
    """Only the controller writes the final archive in serial and distributed runs."""

    def __init__(self, state: Report):
        self.state = state

    def pytest_runtest_logreport(self, report):
        metadata = getattr(report, "ant_case", None)
        case = self.state.cases.setdefault(
            report.nodeid, Case(report.nodeid, report.nodeid.rsplit("::", 1)[-1])
        )
        case.duration += report.duration
        if metadata:
            case.name = metadata["name"]
            case.platform = metadata["platform"]
            case.worker = metadata["worker"]
            for label, media in metadata["captures"]:
                case.captures.append((label, b64decode(media) if case.worker else media))
        if report.failed:
            self.state.failed_phases += 1
            case.status = "FAIL"
            case.error_type = (metadata["error_type"] or "TestFailure") if metadata else "WorkerCrash"
        elif report.skipped and case.status != "FAIL":
            case.status = "SKIP"
        elif report.when == "call" and case.status is None:
            case.status = "PASS"

    @pytest.hookimpl(optionalhook=True)
    def pytest_testnodedown(self, node, error):
        if error:
            self.state.worker_errors.add(node.gateway.id)

    def pytest_sessionfinish(self, session, exitstatus):
        self.state.collection_errors = max(0, session.testsfailed - self.state.failed_phases)
        self.state.write(int(exitstatus))


@pytest.fixture(scope="session")
def ant_browser():
    with sync_playwright() as playwright:
        browser = playwright.chromium.launch()
        try:
            yield browser
        finally:
            browser.close()


@pytest.fixture
def ant_screenshot_mask():
    """Override with selectors for project-specific sensitive content."""
    return ("input[type=password]", "[data-ant-mask]")


@pytest.fixture
def ant_browser_page(ant_browser, ant_screenshot_mask, request):
    context = ant_browser.new_context()
    try:
        page = context.new_page()
        if request.config.getoption("ant_output"):
            pending = []

            def capture(label):
                if page.is_closed():
                    return
                try:
                    mask = [page.locator(selector) for selector in ant_screenshot_mask]
                    pending.append((label, page.screenshot(mask=mask, timeout=2000)))
                except Error:
                    _LOG.warning("Ant could not capture a browser screenshot")

            request.node.stash[_CAPTURE] = capture, pending
        yield page
    finally:
        context.close()


@pytest.fixture
def ant_page(ant_browser_page, request):
    def create(kind: type[AntPage]):
        page = kind()
        capture_state = request.node.stash.get(_CAPTURE, None)
        capture = capture_state[0] if capture_state and request.config.getoption("ant_capture_step") else None
        page._bind(ant_browser_page, request.config.getoption("ant_timeout"), capture)
        return page

    return create


@pytest.fixture
def ant_base_url(pytestconfig):
    value = pytestconfig.getoption("ant_base_url")
    if not value:
        raise pytest.UsageError("Pass --ant-base-url or override the ant_base_url fixture")
    return value


@pytest.fixture
def ant_api(ant_base_url) -> Iterator[AntAPI]:
    with AntAPI(ant_base_url) as client:
        yield client
