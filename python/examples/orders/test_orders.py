from pages import OrdersPage


def test_order_status_matches_the_api(ant_page, ant_api, ant_base_url):
    order = ant_api.get("/api/orders/DEMO-001")
    assert order.status_code == 200

    page = ant_page(OrdersPage)
    page.open(ant_base_url)
    page.form.search("DEMO-001")
    assert page.status.wait_for_text(order.json()["status"])


def test_unknown_order_returns_not_found(ant_api):
    response = ant_api.get("/api/orders/DOES-NOT-EXIST")
    assert response.status_code == 404
    assert response.json()["status"] == "NOT_FOUND"
