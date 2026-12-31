# LisaAI

Minimal Android starter for the Lisa AI assistant, written in Kotlin with Jetpack Compose.

## Layout

- `app/src/main/java/com/lisa/ai/core/LisaCore.kt` — UI states, turn request/response models, and the `LisaAiEngine` contract.
- `app/src/main/java/com/lisa/ai/MainActivity.kt` — minimal Compose entry screen.
- `.github/workflows/build_apk.yml` — builds the debug APK and uploads it as a workflow artifact.

## Push from this workspace

`LisaAI/` is a standalone project. Create an empty `LisaAI` repository on GitHub, then run:

```bash
cd LisaAI
git init
git add .
git commit -m "Initial LisaAI Android project"
git branch -M main
git remote add origin https://github.com/<your-username>/LisaAI.git
git push -u origin main
```

Alternatively, with the GitHub CLI:

```bash
cd LisaAI
gh repo create LisaAI --public --source=. --remote=origin --push
```

The workflow is inside `LisaAI/.github/workflows/`, so push `LisaAI/` as the repository root. GitHub does not run workflows located in a subfolder of another repository.

## Download the APK from GitHub Actions

1. Open the `LisaAI` repository on GitHub and go to **Actions**.
2. Select **Build Debug APK**, then open the latest successful run (or click **Run workflow** to start one manually).
3. In the **Artifacts** section, download **app-debug-apk**.
4. Unzip the download to get `app-debug.apk` and install it on an Android device.

The workflow runs on pushes to `main`/`master`, pull requests, and manual dispatches.
