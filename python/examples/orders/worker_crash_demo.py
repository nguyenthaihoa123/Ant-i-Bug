import os


def test_worker_result_before_crash():
    assert True


def test_worker_stops_before_finishing():
    os._exit(7)
