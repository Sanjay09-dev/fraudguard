import pandas as pd

from train import chronological_split


def test_chronological_split_sorts_time_and_uses_fixed_boundaries():
    rows = pd.DataFrame({
        "Time": [19, 0, 18, 1, 17, 2, 16, 3, 15, 4,
                 14, 5, 13, 6, 12, 7, 11, 8, 10, 9],
        "Class": [int(time % 3 == 0) for time in
                  [19, 0, 18, 1, 17, 2, 16, 3, 15, 4,
                   14, 5, 13, 6, 12, 7, 11, 8, 10, 9]],
    })

    fit, validation, test = chronological_split(rows)

    assert [len(fit), len(validation), len(test)] == [14, 3, 3]
    assert fit["Time"].tolist() == list(range(14))
    assert validation["Time"].tolist() == [14, 15, 16]
    assert test["Time"].tolist() == [17, 18, 19]
    assert sum(part["Class"].sum() for part in (fit, validation, test)) == rows["Class"].sum()
