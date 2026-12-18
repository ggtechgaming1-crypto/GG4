# GG4 0.1.1 test build

This source test is separate from the archived, phone-tested Save Fix V2 APK in
the `save-fix-v2-apk` branch. The archived APK is not used as an input to this
build. The pinned CB183 runtime is restored from the original GG4 bootstrap
archive as in the existing main build.

Push source changes to `save-fix-0.1.1`. The **GG4 V2 Test Build** workflow
checks the source, compiles the debug APK and publishes the verified
`GG4-v2-source-test` artifact. Do not merge the APK archive branch.

## Phone checks before merging

- Keep the production app and its saves. Install the debug build beside it
  (`com.ggtech.gg4.sourcev2`), not over the production app or earlier test apps. If Android reports a
  signature conflict with an existing development build, do not clear or uninstall
  it to get past the conflict without first backing up that build's saves.
- With the game closed, open **System → Save Data**. Import a matching DmC
  backup (`CUSA01022`), check the preview and confirm. Launch DmC and make sure
  **Continue** loads the expected checkpoint. With the game closed again,
  export, import the same ZIP, and check that the existing-slot confirmation
  is shown. Check the Bachata-compatible round trip in Bachata as well.
- Move the left touch stick slightly, test straight and diagonal movement,
  and release it. Try moving and jumping together. The character should not
  keep moving after release.
- At the same gameplay scene and resolution, disable frame generation, choose
  a render FPS limit of 30, and compare new renderer frames and guest submit
  rates. Repeat in Auto. Do not count display refresh as rendered FPS.
- Verify the HUD toggles independently and **Captain Blood** report controls
  are in **Logs**, not **Graphics**.

A green workflow proves the code built and the automated checks passed. It does
not replace the gameplay and save checks.
