# Golpokar 720-Video Production Campaign Index

This file tracks the complete metadata index and summary for the 720 host-rendered validation videos **without** committing heavy `.mp4` binaries into Git.

## Campaign Summary (`campaign_720/master_report.json`)
- **Total Videos:** `720`
- **MP4 Encoded OK / Failed:** `720` / `0`
- **`ffprobe` H.264/AAC Checked / Passed:** `83` / `83`
- **Consistency Audit Passed:** `720` / `720`
- **Codec Roundtrip Passed:** `720` / `720`
- **Motion Diff Passed:** `720` / `720`
- **Series Chains Tested:** `108` (`108` unique series keys)
- **Bug Hits / Unique Root Causes:** `0` / `0`
- **Elapsed Host Render Time:** `74.8s`
- **Real Device Verified:** `False` (Host campaign — physical Android device testing still pending)

## Video Storage Strategy (Keep Git Fast & Clean)
- All generated `.mp4` files and large campaign output folders (~480 MiB total; `campaign_720/` is ~45 MiB) are excluded via `.gitignore`.
- Reproducible generator code (`GolpokarProductionScale720CampaignTest.kt` + `Production720Catalog.kt`) and this lightweight manifest (`docs/demo_720_manifest.json`) are committed to Git.
- **Recommended distribution:** Attach curated showcase MP4s to **GitHub Releases** or external object storage (Cloud Storage / S3 / Drive) and link them here.
- **Optional Git LFS:** If your team later wants video binaries in Git, run `git lfs install && git lfs track "*.mp4"`.

## Category Breakdown
| Category | Count |
|---|---:|
| `series_3ep` | 270 |
| `standalone_diverse` | 120 |
| `series_10ep` | 80 |
| `vehicle_stress` | 70 |
| `movement_stress` | 56 |
| `series_5ep` | 45 |
| `educational_stress` | 19 |
| `weather_outdoor` | 10 |
| `weather_rain_stopped` | 10 |
| `weather_indoor_guard` | 10 |
| `voice_camera_stress` | 10 |
| `manual_vs_auto_regression` | 10 |
| `acceptance_series_5ep` | 5 |
| `acceptance_extra` | 4 |
| `acceptance_hero_5min` | 1 |

## Language Breakdown
| Language | Count |
|---|---:|
| `Bangla` | 386 |
| `Mixed` | 136 |
| `Banglish` | 99 |
| `English` | 99 |

## Visual Style Breakdown
| Style | Count |
|---|---:|
| `cartoon2d` | 276 |
| `3d` | 74 |
| `storybook` | 74 |
| `anime` | 74 |
| `kids` | 74 |
| `handdrawn` | 74 |
| `comic` | 74 |

## Genre Breakdown
| Genre | Count |
|---|---:|
| `travel` | 83 |
| `action` | 69 |
| `educational` | 43 |
| `nature` | 43 |
| `moral` | 42 |
| `family` | 32 |
| `friendship` | 32 |
| `mystery` | 32 |
| `comedy` | 32 |
| `drama` | 32 |
| `emotional` | 29 |
| `fantasy` | 23 |
| `survival` | 23 |
| `adventure` | 22 |
| `detective` | 22 |
| `science` | 17 |
| `historical` | 14 |
| `school` | 13 |
| `village` | 13 |
| `city` | 13 |
| `kids` | 13 |
| `problem_solving` | 13 |
| `environmental` | 13 |
| `technology` | 13 |
| `space` | 13 |
| `future` | 13 |
| `human_interest` | 13 |

## Regenerate Locally
```bash
./gradlew :app:testDebugUnitTest --tests "com.example.GolpokarProductionScale720CampaignTest"
```

## Sample Index (First 20 + Last 10 of 720)
| ID | Category | Language | Genre | Style | Location | Action | Chars | Audit | Motion % | Series |
|---|---|---|---|---|---|---|---:|---:|---:|---|
| `V001` | `standalone_diverse` | Bangla | `educational` | `cartoon2d` | `village` | `walk` | 2 | 100 | 40.2% | — |
| `V002` | `standalone_diverse` | Banglish | `science` | `3d` | `vroad` | `run` | 3 | 100 | 47.8% | — |
| `V003` | `standalone_diverse` | English | `moral` | `storybook` | `river` | `sit` | 4 | 100 | 36.7% | — |
| `V004` | `standalone_diverse` | Mixed | `family` | `anime` | `school` | `stand` | 5 | 100 | 33.1% | — |
| `V005` | `standalone_diverse` | Bangla | `friendship` | `kids` | `city` | `stand_up` | 2 | 100 | 44.5% | — |
| `V006` | `standalone_diverse` | Banglish | `adventure` | `handdrawn` | `croad` | `climb_stairs` | 3 | 100 | 36.5% | — |
| `V007` | `standalone_diverse` | English | `mystery` | `comic` | `dhaka` | `climb_stairs_down` | 4 | 100 | 41.2% | — |
| `V008` | `standalone_diverse` | Mixed | `detective` | `cartoon2d` | `traffic` | `jump` | 5 | 100 | 27.3% | — |
| `V009` | `standalone_diverse` | Bangla | `comedy` | `3d` | `sylhet` | `dance` | 2 | 100 | 41.8% | — |
| `V010` | `standalone_diverse` | Banglish | `drama` | `storybook` | `coxs` | `wave` | 3 | 100 | 46.7% | — |
| `V011` | `standalone_diverse` | English | `emotional` | `anime` | `sundarban` | `look` | 4 | 100 | 41.9% | — |
| `V012` | `standalone_diverse` | Mixed | `historical` | `kids` | `barishal` | `turn` | 5 | 100 | 43.7% | — |
| `V013` | `standalone_diverse` | Bangla | `fantasy` | `handdrawn` | `rajshahi` | `cry` | 2 | 100 | 46.5% | — |
| `V014` | `standalone_diverse` | Banglish | `action` | `comic` | `tree` | `laugh` | 3 | 100 | 19.3% | — |
| `V015` | `standalone_diverse` | English | `survival` | `cartoon2d` | `porch` | `angry` | 4 | 100 | 37.2% | — |
| `V016` | `standalone_diverse` | Mixed | `travel` | `3d` | `ctg` | `surprise` | 5 | 100 | 45.9% | — |
| `V017` | `standalone_diverse` | Bangla | `nature` | `storybook` | `bandarban` | `write` | 2 | 100 | 41.6% | — |
| `V018` | `standalone_diverse` | Banglish | `school` | `anime` | `rangpur` | `read` | 3 | 100 | 22.8% | — |
| `V019` | `standalone_diverse` | English | `village` | `kids` | `mymen` | `eat` | 4 | 100 | 17.0% | — |
| `V020` | `standalone_diverse` | Mixed | `city` | `handdrawn` | `room` | `pickup` | 5 | 100 | 45.1% | — |
| `V711` | `educational_stress` | Bangla | `educational` | `cartoon2d` | `observatory` | `write` | 3 | 100 | 42.2% | — |
| `V712` | `educational_stress` | Bangla | `educational` | `cartoon2d` | `classroom` | `read` | 3 | 100 | 50.9% | — |
| `V713` | `educational_stress` | Bangla | `educational` | `cartoon2d` | `lab` | `write` | 3 | 100 | 35.9% | — |
| `V714` | `educational_stress` | Bangla | `educational` | `cartoon2d` | `observatory` | `read` | 3 | 100 | 19.8% | — |
| `V715` | `educational_stress` | Bangla | `educational` | `cartoon2d` | `classroom` | `write` | 3 | 100 | 59.6% | — |
| `V716` | `acceptance_hero_5min` | Bangla | `educational` | `cartoon2d` | `village` | `walk` | 5 | 100 | 100.0% | — |
| `V717` | `acceptance_extra` | Bangla | `educational` | `cartoon2d` | `vroad` | `ride_rickshaw` | 4 | 100 | 36.3% | — |
| `V718` | `acceptance_extra` | Bangla | `educational` | `cartoon2d` | `city` | `ride_bus` | 4 | 100 | 25.9% | — |
| `V719` | `acceptance_extra` | Bangla | `educational` | `cartoon2d` | `vroad` | `ride_rickshaw` | 4 | 100 | 18.9% | — |
| `V720` | `acceptance_extra` | Bangla | `educational` | `cartoon2d` | `city` | `ride_bus` | 4 | 100 | 43.2% | — |

Full machine-readable index: `docs/demo_720_manifest.json` (720 entries).
