# Sideload Lumiq on iPhone

Use Codemagic to build an unsigned IPA and AltStore Classic to sign and install it. This works from Windows with AltServer, a USB cable and a regular Apple Account. Apple’s free provisioning expires after seven days and limits how many sideloaded apps can be active. On a Mac, you can build directly in Xcode using your Personal Team. [AltStore Classic for Windows](https://faq.altstore.io/altstore-classic/how-to-install-altstore-windows) · [AltStore limits](https://faq.altstore.io/altstore-classic/your-altstore)

## Release build

1. Connect the Lumiq repository to Codemagic. [Workflow configuration](../codemagic.yaml)
2. Start the `ios-sideload` workflow on `main`. It runs the simulator tests and builds an unsigned Release IPA. Download `Lumiq-unsigned.ipa` from the build artifacts.
3. Set up AltServer and AltStore Classic using the Windows instructions above. Connect your iPhone by USB, trust the computer, and enable Developer Mode if prompted.
4. With AltServer running, open **My Apps → +** in AltStore Classic and select the downloaded IPA. Alternatively, hold **Shift** while opening the AltServer tray menu and choose **Sideload .ipa…**. [AltServer direct sideloading](https://faq.altstore.io/release-notes/altserver)
5. Open Lumiq and grant camera access. Use **Refresh All** for an AltStore-managed installation before it expires. A directly sideloaded IPA may need to be reinstalled. Keep the same signing identity and bundle identifier when updating to preserve Lumiq’s data.

## Private Debug build for Cloud Scan

Use `ios-cloud-personal` for the experimental direct Gemini Cloud Scan. This workflow embeds your developer key in the Debug IPA. Download it privately from the temporary build machine over SSH. Use the Release workflow above for an IPA without this developer configuration.

1. Revoke any key previously committed to Git. In your private Lumiq app in Codemagic, create the app-level group `lumiq_cloud_personal` and add a replacement **Secret** named `GEMINI_API_KEY`. Restrict it to the Generative Language API. The workflow uses the model set in `codemagic.yaml`. [Google key guidance](https://ai.google.dev/gemini-api/docs/api-key) · [Codemagic secret variables](https://docs.codemagic.io/yaml-basic-configuration/configuring-environment-variables/)
2. Start `ios-cloud-personal` manually on `main` and enable **SSH/VNC access** before starting. The build tests the model with your project before preparing the IPA. Wait for **PRIVATE DEBUG IPA READY**. [Codemagic remote access](https://docs.codemagic.io/troubleshooting/accessing-builder-machine-via-ssh/)
3. Connect from Git Bash using the SSH details supplied by Codemagic. In a second terminal, download the file printed on the **SCP source** line. Use the port, identity file and any proxy options from the authenticated connection instructions.

   ```sh
   mkdir -p /c/LumiqPrivateTest
   scp -P "$SSH_PORT" -i "$SSH_IDENTITY_FILE" \
     "$SSH_USER@$SSH_HOST:$IPA_PATH" /c/LumiqPrivateTest/Lumiq-CloudScan-Debug-unsigned.ipa
   ```

4. Compare the downloaded SHA-256 with the value printed by the build. In PowerShell, run:

   ```powershell
   (Get-FileHash -Algorithm SHA256 -LiteralPath 'C:\LumiqPrivateTest\Lumiq-CloudScan-Debug-unsigned.ipa').Hash
   ```

5. If the hash matches, run the acknowledgement command printed by the build in the **remote SSH session**. The build removes its copy after acknowledgement or 15 minutes. Keep the Windows copy outside shared or synced folders.

   ```sh
   cd "$CM_BUILD_DIR"
   python3 scripts/build_personal_cloud_ipa.py downloaded --sha256 "$MATCHING_SHA256"
   ```

6. Sign and install the Debug IPA as above. In Lumiq, select the iPhone camera, enable automatic composition and AI Guide, then long-press AI Guide and choose **Cloud AI Scan (Experimental)**. Use a non-sensitive test scene and turn Auto Zoom off for the first check. Confirm the result locks a composition and that capture still requires the shutter button.
7. Delete the private IPA after testing and revoke the key when it is no longer needed. Revocation also disables Google access from copies of the IPA you no longer control.

If the provider check fails, use the stage and HTTP status in the build output to check model availability, key restrictions or quota. The [validation workflow](../.github/workflows/validation.yml) checks private packaging with a fixture key. Live Google access and installation require a personal build and an iPhone.
