# baselineprofile

Records `MainActivity` startup on an unlocked Android device (API 33 or later, screen on) and writes
the profiles to `app/src/main/generated/baselineProfiles/`, which release and profile both ship.

    ./gradlew :app:generateBaselineProfile -Pandroid.injected.androidTest.leaveApksInstalledAfterRun=true

The property keeps the profile build installed after the run, with its data.
