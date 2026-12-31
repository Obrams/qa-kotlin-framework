# Contributing

Use JDK 21 and the checked-in Gradle wrapper. On Windows, replace
`./gradlew` with `gradlew.bat`. Fork the repository, create a branch from
`main`, and run the local checks before opening a pull request.

```sh
./gradlew offlineTest
./gradlew ktlintCheck
```

For a bug fix, add a test that fails on the original code. Place core tests in
`src/test/kotlin/com/automation/core` and tag them with `@Tag("offline")`.
Use a fresh loopback server on port 0 for HTTP fixtures and close it after
each test. JUnit runs tests concurrently, so avoid shared mutable fixtures.

Run `./gradlew apiTest` or `./gradlew uiTest` when changing the corresponding
integration layer. These suites contact public services. Use synthetic data
and remove credentials and personal information from logs and reports.

Describe the behavior change, tests run and any skipped checks. Link the
issue if one exists. For sensitive reports, follow [SECURITY.md](SECURITY.md).
