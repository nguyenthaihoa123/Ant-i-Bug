from urllib.parse import urlsplit

import httpx


class AntAPI(httpx.Client):
    """A per-test REST client configured against a single base URL."""

    def __init__(self, base_url: str, *, timeout: float = 10.0, **options):
        parsed = urlsplit(base_url)
        if parsed.scheme not in {"http", "https"} or not parsed.hostname or parsed.username is not None:
            raise ValueError("Ant API requires an HTTP(S) base URL without credentials")
        super().__init__(base_url=base_url, timeout=timeout, trust_env=False, **options)
