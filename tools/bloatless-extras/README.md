# Brand extras list (phones)

`make.py` turns UAD-ng's `uad_lists.json` into `core/spec/src/main/resources/tv/cleanyour/core/spec/phone-extras.tsv`,
the list the app's Brand extras screen reads. UAD-ng is GPL-3.0-or-later, like Bloatless since 1.2.0.

Refresh (pick a UAD-ng commit, review its changes, then):

    curl -sfL -o /tmp/uad/uad_lists.json \
      https://raw.githubusercontent.com/Universal-Debloater-Alliance/universal-android-debloater-next-generation/<sha>/resources/assets/uad_lists.json
    python3 -I tools/bloatless-extras/make.py /tmp/uad/uad_lists.json \
      core/spec/src/main/resources/tv/cleanyour/core/spec/facts.tsv tools/bloatless-extras/names.tsv \
      core/spec/src/main/resources/tv/cleanyour/core/spec/phone-extras.tsv --commit <sha> \
      --careful tools/bloatless-extras/careful.tsv

Then update the commit in `PhoneExtrasTest.bundledIsPinned` and in THIRD-PARTY-NOTICES, run the tests and
release a new app version. `names.tsv` gives short names where UAD's description has none; `careful.tsv` lists Recommended packages
Bloatless shows unticked (calls, the only camera, emergency features).
