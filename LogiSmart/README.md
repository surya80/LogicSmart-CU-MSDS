# LogiSmart India — Smart Delivery Route and Resource Optimization

MSDS-MINOR-OPT-001 | Java 17-compatible, dependency-free academic prototype.

## Quick start (Windows 11)

1. Extract the entire ZIP to a writable folder. Open the extracted `LogiSmart` folder.
2. Install a JDK version 17 or later and add its `bin` directory to PATH. Confirm `java -version` and `javac -version` work in Command Prompt.
3. Run `build.bat`, then `test.bat`. The tests should print **Total: 15 passed**.
4. Run `run.bat` and leave that window open. Visit `http://localhost:8080` in your browser.
5. For a batch run, execute `batch.bat 30 35` (days, km/h); files are written to `results/`, leaving original evidence unchanged.
6. Stop the server with Ctrl+C. If port 8080 is in use: `set PORT=8081` and run `run.bat` again; open `http://localhost:8081`.

In PowerShell, use `.\build.bat`, `.\test.bat`, `.\run.bat`; set the environment with `$env:PORT = '8081'`. In IntelliJ IDEA, open the extracted folder as a project, select JDK 17+, mark `src` as Sources Root and run `Main` with program arguments `serve data` and the working directory set to the project root. No Maven or internet download is required after installing a JDK.

## Linux/macOS

Run `sh test.sh` then `sh run.sh`. For batch results use `sh batch.sh 30 35`. These scripts use the same compilation and execution commands tested on Linux.

## Data and planning

`data/` contains copies of the supplied orders, vehicles and zone matrix in XLSX format and CSV equivalents. The loader prefers `.xlsx` when both forms exist. The browser upload page accepts the three files in either supported format. The XLSX reader supports the supplied simple worksheet structure and cell values, not arbitrary spreadsheets, formulas or macro execution.

The model assumes an undated static order backlog, 08:00 shift starts, default uniform 35 km/h speed, a 30-day horizon, return-to-hub trips, and preferred (soft) delivery windows. Hard constraints: compatible vehicle type, available vehicle, matching origin hub, per-trip payload, daily working minutes, unique order allocation. The algorithm is greedy, not a proven global optimum. The data contain zone-to-zone distances rather than street-level coordinates.

## Suggested demonstration (6–8 minutes)

- Show 1,800 orders, 52 vehicles of which 47 are available, four hubs, eight zones.
- Run the default plan: 1,800 allocated, 0 exceptions, 453 trips, 7 working days, 30,908.36 km, estimated cost INR 332,710.02.
- Explain matched historical planned-distance proxy: 77,598.98 km; optimized reduction 60.17%, but accounting may differ. Same-matrix individual round-trip benchmark: 103,670.46 km; modeled reduction 70.19%. Historical on-time and modeled window compliance have different definitions.
- Scroll through ordered trip routes and download CSV. Set horizon to 1 day: 401 allocated, 1,399 unallocated; discuss why coverage matters. Set 30 days at 25 km/h: 1,800 allocated in 10 days.
- Show XLSX/CSV upload and validation. Execute `test.bat` and explain the invariant test and known-distance fixture.
- Show report and workbook; explain assumptions and limitations, including no actual dispatch dates, traffic, street-level routing, or measured financial savings.

## Project structure

- `src/Main.java`: records, data validation, allocation, routing, metrics, export, web interface.
- `src/Xlsx.java`: dependency-free XLSX parser.
- `src/Tests.java`: 15 automated tests.
- `data/`: supplied data in XLSX and CSV.
- `evidence/`: actual test/HTTP logs, batch CSV results, sensitivity runs, captured HTML and offline-rendered screenshots of actual responses.
- `submission/`: completed university Word workbook, technical report and completed Excel workbooks.

## Optional Docker deployment

If Docker is installed, run `docker build -t logismart .` then `docker run --rm -p 8080:8080 logismart` and browse to `http://localhost:8080`. This Dockerfile is provided as a proposed deployment; Docker was unavailable in the test environment, so the image build and container runtime were not executed. No public cloud deployment was performed. The application is a local academic prototype, not production-hardened.

## Verification scope

Source compiled with `javac --release 17`; execution and 15 tests passed using OpenJDK 21.0.12.1 on Linux. GET/POST HTTP endpoints, valid XLSX/CSV uploads, invalid controls/files, and route CSV equality were tested. Live browser navigation was blocked by the environment; screenshots are offline Chromium renders of actual HTTP responses, not proof of live interactive testing. Windows and Docker execution still need local confirmation. The student identity, enrollment number, batch, declaration/signature and date must be verified and filled by the student before submission. Follow university policy on AI assistance and do not sign an inaccurate declaration.
