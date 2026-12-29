from antibug import AntComponent, AntPage, LocatorSpec, component, element


class OrderForm(AntComponent):
    order_id = element(LocatorSpec("label", "Order ID"))
    submit = element(
        LocatorSpec("xpath", ".//button[@id='legacy'] | .//button[@id='old']"),
        LocatorSpec("test_id", "find-order"),
    )

    def search(self, order_id: str):
        self.order_id.input_value(order_id)
        self.submit.click_element()


class OrdersPage(AntPage):
    form = component(OrderForm, LocatorSpec("test_id", "order-form"))
    status = element(LocatorSpec("test_id", "order-status"))

    def open(self, base_url: str):
        self.browser_page.goto(base_url)
