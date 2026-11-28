# Build Aether online (no Android Studio needed)

1. Create/sign in to a GitHub account at https://github.com.
2. Create a new **private** repository named `Aether`.
3. Upload the contents of this project folder (the files inside `AetherAndroid`, not the outer folder) to the repository. Make sure `.github/workflows/build-apks.yml` is included. If uploading through the website, enable showing hidden files so `.github` is included; alternatively upload the ZIP using GitHub's web UI only if it extracts files (ordinary repository upload does not automatically extract ZIPs).
4. Open the repository's **Actions** tab.
5. Select **Build Aether APKs** on the left and click **Run workflow**. If prompted, choose the `main` branch.
6. Wait for the run to finish with a green check.
7. Open the completed run. Under **Artifacts**, download `Aether-Android-APKs.zip`.
8. Extract that artifact ZIP. It contains the Free and Pro debug APKs.

The workflow builds `freeDebug` and `proDebug` using Java 17 and Gradle 8.9. This builds APKs; it does not sign them for Play Store release. The Pro tier's payment entitlement still needs a real payment/verification backend before selling it.
