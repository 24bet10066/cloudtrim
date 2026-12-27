# CloudTrim browser demo

This branch publishes a browser-only cost review on GitHub Pages. The Spring Boot, PostgreSQL, tenant authentication and AI briefing code lives on [main](https://github.com/24bet10066/cloudtrim). The demo needs no credentials. It never calls a cloud API or changes resources.

The 35-resource CSV was exported from DemoCloudScanner. The other CSVs are the two example exports from main. The browser implements the four Java rules with integer cents. Comparison against Spring Boot on the three samples covered every resource name, rule, severity and estimated cost.

| Inventory | Findings | Estimated monthly waste |
| --- | ---: | ---: |
| Demo | 14 | $2,156.15 |
| AWS | 4 | $372.65 |
| Azure | 4 | $368.15 |

These are synthetic estimates. Review each finding before changing infrastructure. Open, resolved and ignored statuses are local to the current view. Import accepts one provider per UTF-8 file, up to 1,000 resources and 1 MiB. Use unique IDs and standard decimal notation. Export downloads the filtered findings.

To run locally, serve this directory with `python3 -m http.server 8000 --bind 127.0.0.1`.
