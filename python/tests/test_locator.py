from time import monotonic

import pytest
from playwright.sync_api import TimeoutError

from antibug import AntPage, LocatorSpec, element


class Controls(AntPage):
    primary = element(
        LocatorSpec("xpath", "//button[@data-old='yes'] | //button[@name='backup']"),
        LocatorSpec("test_id", "last"),
    )
    input = element(LocatorSpec("css", ".candidate"), LocatorSpec("label", "Name"))
    union = element(LocatorSpec("xpath", "(//button[@name='none'] | //button[@data-testid='last'])[1]"))
    banner = element(LocatorSpec("css", "svg"), LocatorSpec("test_id", "banner"))


def test_click_skips_unusable_matches_and_dispatches_once(ant_page, ant_browser_page):
    ant_browser_page.set_content("""
    <style>#screen { position:fixed; inset:0; opacity:.15; z-index:1; } #active { position:relative; z-index:2; }</style>
    <button data-old="yes" hidden>Hidden</button>
    <button data-old="yes" disabled>Disabled</button>
    <button data-old="yes">Covered</button>
    <button name="backup" id="active" onclick="document.body.dataset.clicked = +(document.body.dataset.clicked || 0) + 1">Backup</button>
    <button data-testid="last">Last</button><div id="screen"></div>
    """)
    page = ant_page(Controls)
    page.primary.click_element()
    assert ant_browser_page.locator("body").get_attribute("data-clicked") == "1"


def test_deferred_locator_resolves_replaced_dom(ant_page, ant_browser_page):
    ant_browser_page.set_content('<button name="backup">Old</button>')
    primary = ant_page(Controls).primary
    ant_browser_page.evaluate("""() => {
      document.querySelector('button').outerHTML = '<button name="backup">New</button>';
      document.querySelector('button').addEventListener('click', (event) => {
        event.target.textContent = 'Clicked';
      });
    }""")
    primary.click_element()
    assert primary.wait_for_text("Clicked")


def test_read_and_fill_choose_by_capability(ant_page, ant_browser_page):
    ant_browser_page.set_content('<span class="candidate">Heading</span><label>Name <input></label>')
    field = ant_page(Controls).input
    field.input_value("Ant")
    assert field.get_value() == "Ant"


def test_waits_use_all_alternatives_and_preserve_nested_xpath_union(ant_page, ant_browser_page):
    ant_browser_page.set_content('<button data-old="yes" hidden>Old</button><button data-testid="last">New</button>')
    controls = ant_page(Controls)
    assert controls.primary.wait_until_visible()
    assert not controls.primary.wait_until_invisible(timeout=0.1)
    assert controls.union.wait_for_text("New")


def test_locator_alternatives_share_one_timeout(ant_page, ant_browser_page):
    ant_browser_page.set_content('<button data-old="yes" disabled>Old</button><button name="backup" disabled>Backup</button>')
    started = monotonic()
    with pytest.raises(TimeoutError, match="no actionable match"):
        ant_page(Controls).primary.click_element(timeout=0.25)
    assert monotonic() - started < 0.6


def test_text_reads_svg_and_keeps_searching_for_expected_text(ant_page, ant_browser_page):
    ant_browser_page.set_content("""
    <svg width="100" height="30"><text y="16">Legacy</text></svg>
    <span data-testid="banner">Ready</span>
    """)
    banner = ant_page(Controls).banner
    assert banner.get_text() == "Legacy"
    assert banner.wait_for_text("Ready", timeout=0.6)


def test_covered_duplicates_leave_time_for_the_next_locator(ant_page, ant_browser_page):
    legacy_buttons = '<button data-old="yes">Legacy</button>' * 12
    ant_browser_page.set_content(f"""
    <div style="position:relative">
      {legacy_buttons}
      <div style="position:absolute;inset:0;z-index:1"></div>
    </div>
    <button name="backup" onclick="this.dataset.clicks = +(this.dataset.clicks || 0) + 1">Backup</button>
    """)
    ant_page(Controls).primary.click_element(timeout=0.9)
    assert ant_browser_page.get_by_role("button", name="Backup").get_attribute("data-clicks") == "1"
