{
  description = "Goal Gardens: fill the day, grow the week, keep the garden";

  inputs.nixpkgs.url = "github:NixOS/nixpkgs/nixpkgs-unstable";

  outputs = { self, nixpkgs }:
    let
      system = "x86_64-linux";
      pkgs = import nixpkgs {
        inherit system;
        config = {
          allowUnfree = true;
          android_sdk.accept_license = true;
        };
      };

      buildTools = "37.0.0";
      platform = "37.2";
      # Emulator image. API 34 "default" is plain AOSP: small, and quick to boot.
      imageApi = "34";
      imageType = "default";
      abi = "x86_64";

      # For building: small, no emulator.
      android = pkgs.androidenv.composeAndroidPackages {
        buildToolsVersions = [ buildTools ];
        platformVersions = [ platform ];
        includeEmulator = false;
        includeSystemImages = false;
        includeNDK = false;
        includeSources = false;
      };
      # For running: only fetched by `nix run .#emulator`.
      emulatorSdk = (pkgs.androidenv.composeAndroidPackages {
        buildToolsVersions = [ ];
        platformVersions = [ imageApi ];
        includeEmulator = true;
        includeSystemImages = true;
        systemImageTypes = [ imageType ];
        abiVersions = [ abi ];
        includeNDK = false;
        includeSources = false;
      }).androidsdk;
      sdk = "${android.androidsdk}/libexec/android-sdk";
      jdk = pkgs.jdk21;

      env = ''
        export ANDROID_HOME="${sdk}"
        export ANDROID_SDK_ROOT="${sdk}"
        export JAVA_HOME="${jdk.home}"
        # Use the Nix-built aapt2, so the build also works on NixOS.
        export GRADLE_OPTS="-Dorg.gradle.project.android.aapt2FromMavenOverride=${sdk}/build-tools/${buildTools}/aapt2 ''${GRADLE_OPTS:-}"
        export PATH="${pkgs.lib.makeBinPath [ jdk pkgs.gradle_9 android.androidsdk android.platform-tools ]}:$PATH"
      '';

      script = name: text: {
        type = "app";
        program = "${pkgs.writeShellScript name ''
          set -euo pipefail
          ${env}
          ${text}
        ''}";
      };
    in
    {
      devShells.${system}.default = pkgs.mkShell {
        packages = [ jdk pkgs.gradle_9 android.androidsdk android.platform-tools ];
        shellHook = env;
      };

      apps.${system} = {
        # nix run .#emulator [-- extra emulator flags]
        emulator = script "goalgardens-emulator" ''
          export ANDROID_HOME="${emulatorSdk}/libexec/android-sdk"
          export ANDROID_SDK_ROOT="$ANDROID_HOME"
          export PATH="${emulatorSdk}/bin:$PATH"
          export ANDROID_USER_HOME="''${GOALGARDENS_AVD_HOME:-$PWD/.android-home}"
          export ANDROID_AVD_HOME="$ANDROID_USER_HOME/avd"
          mkdir -p "$ANDROID_AVD_HOME"
          if [ ! -d "$ANDROID_AVD_HOME/goalgardens.avd" ]; then
            echo no | avdmanager create avd --force -n goalgardens \
              -k "system-images;android-${imageApi};${imageType};${abi}" \
              -p "$ANDROID_AVD_HOME/goalgardens.avd"
            cat >> "$ANDROID_AVD_HOME/goalgardens.avd/config.ini" <<CFG
          hw.lcd.width=1080
          hw.lcd.height=2340
          hw.lcd.density=420
          hw.keyboard=yes
          hw.ramSize=3072
          CFG
          fi
          accel=()
          if [ ! -w /dev/kvm ]; then
            echo "warning: /dev/kvm is not available, so the emulator will be very slow." >&2
            echo "         Turn on virtualisation (SVM / VT-x) in the BIOS to fix this." >&2
            export ANDROID_I_WANT_MY_TCG=yes
            accel=(-accel off -no-boot-anim)
          fi
          exec emulator -avd goalgardens -no-snapshot -no-metrics \
            -gpu "''${EMULATOR_GPU:-swiftshader_indirect}" "''${accel[@]}" "$@"
        '';

        # nix run .#install   build, install and open on the connected device/emulator
        install = script "goalgardens-install" ''
          gradle :app:assembleDebug
          adb install -r app/build/outputs/apk/debug/app-debug.apk
          adb shell am start -n garden.goalgardens/.MainActivity
        '';

        # nix run .#test
        test = script "goalgardens-test" ''gradle :app:testDebugUnitTest "$@"'';
      };
    };
}
