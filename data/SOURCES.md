# FlightScope India · data notes

This frozen release has 66,428 rows. The app does not contact any airline or tracking service. The route, punctuality and cancellation series answer different questions. There is no join between them.

## Route durations (R)

- Source: [RouteGap, revision 461c3f9](https://github.com/Routegap/routegap/tree/461c3f9083b483a1a3cf803c57d6e77a42ecfaf2/data/legs), 74 daily files for 1 October through 13 December 2026. The source CSV files were checked against the Git blob IDs for that revision. Flight data © [adsb.lol](https://adsb.lol/) contributors, via RouteGap. Airport codes and city labels are from [OurAirports](https://ourairports.com/data/) (public domain), via [RouteGap's India list](https://github.com/Routegap/routegap/blob/461c3f9083b483a1a3cf803c57d6e77a42ecfaf2/data/airports_india.csv).
- Scope: 63,678 records, 604 directional airport pairs, 53 airport codes. The original 196,651 tracking legs include incomplete tracks, missing carriers and other observations that do not qualify. Only complete or complete_inferred legs with both timestamps, known airline and flight number, two distinct Indian endpoints in the airport list, and 10–360 minutes elapsed are included. Repeated route + precise departure time + flight number identities are kept once. Times use IST (UTC+05:30); filter boundaries are inclusive and apply to the **takeoff** date. Source files are grouped in UTC, so calendar counts need not agree. The first and last days, like the rest of the series, need not represent full operating days.
- 31,710 rows have both endpoints marked seen. [RouteGap's method](https://github.com/Routegap/routegap/blob/461c3f9083b483a1a3cf803c57d6e77a42ecfaf2/scripts/build_legs.py) uses tracking near airports, not airline-confirmed timestamps. The other 31,968 have at least one inferred endpoint and are hidden by default. An inferred airport may be wrong, especially near neighbouring airports. A missing track does not mean a cancellation. No matched schedule or AeroDataBox feed is bundled.
- Elapsed seconds are rounded once from the source timestamps. The displayed takeoff time drops fractional seconds. The chart uses the median duration of legs taking off within each IST hour; the 90th percentile is nearest-rank. Missing bins are blank, not zero. Very small samples can be misleading. This is **airborne duration**, not gate time, delay against a timetable, or a forecast.

## Daily on-time percentages (T)

[Ministry of Civil Aviation](https://www.civilaviation.gov.in/) data via [Vonter / india-aviation-traffic, revision 48d20c2](https://github.com/Vonter/india-aviation-traffic/blob/48d20c281f16ba9ce12319dbccc8d592e6299211/aggregated/daily.csv). Credit: [DGCA](https://www.dgca.gov.in/digigov-portal/) and Ministry of Civil Aviation. Kept valid airline on-time percentages dated 1 January 2025 through 20 September 2026. Rejected missing values and malformed percentages, and standardized carrier capitalization. There are 2,707 values over 542 reported dates, with gaps including August 2026. The source does not supply route, flight counts or a weighting basis for those percentages. No monthly average or inferred number of delayed flights is shown.

## Airline cancellation facts (C)

- [Rajya Sabha, unstarred question 42, 22 July 2024, Annex I](https://sansad.in/getFile/annex/265/AU42_TlQnNd.pdf?source=pqars): 35 airline rows. Scheduled departures and cancellations respectively: 996,253 and 6,413 in 2022; 1,059,166 and 7,427 in 2023; 456,919 and 7,030 in **January–May only** of 2024. The app calculates 100 × cancelled / scheduled. The period end is not the date of a flight.
- [Lok Sabha, unstarred question 52, annexure](https://sansad.in/getFile/lsapps/loksabhaquestions/annex/187/AU52_Dr1X33.pdf?source=lsapps): December 2025 only. Eight airline rows, 6,890 cancellations and 966,864 affected passengers. The table does not provide scheduled departures, so no cancellation rate is calculated.
- Carrier grouping and operating periods vary; do not assign airline-level figures to specific airports or routes. [Rajya Sabha AU993](https://sansad.in/getFile/annex/270/AU993_b7Xt1P.pdf?source=pqars) explains the limits of the cancellation series.

## Distribution and schema

The derived flight-observation and daily punctuality databases are distributed here under the [Open Database License 1.0](https://opendatacommons.org/licenses/odbl/1-0/). [License text](ODbL-1.0.txt). Retain attribution and license notices on reuse. These terms concern the databases, not a grant of rights to the upstream documents or the Java source. The government annexes and their underlying sources are credited above; only factual totals are included, not copies of the documents.

The machine-readable data is included in full. Decompress `india.tsv.gz` as UTF-8 TSV (no header). Each row is one of:
- `R:origin-destination / date / airline / takeoff time / elapsed seconds / Seen or Inferred`
- `T:month / date / airline / - / published percentage / -`
- `C:period-end / period-end / airline / scheduled or - / cancelled / affected passengers or -`

Here slashes separate fields in the description; the actual separator is a tab. `airports.tsv` maps codes to source city labels. The compressed archive SHA-256 is `8c3bb9382e529caa1da93cf1a8c086e07c457a9c812feb0ffc8a2a70c5b6816b`.
