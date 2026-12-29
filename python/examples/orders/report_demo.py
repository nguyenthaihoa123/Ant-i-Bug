import pytest

from pages import OrdersPage


def test_deliberate_report_failure(ant_page, ant_base_url):
    page = ant_page(OrdersPage)
    page.open(ant_base_url)
    page.form.search("DEMO-001")
    assert page.status.wait_for_text("READY")
    pytest.fail("Intentional failure used to verify Ant's screenshot export")


@pytest.mark.skip(reason="Intentional skip used to verify Ant's report export")
def test_deliberate_report_skip():
    pass
