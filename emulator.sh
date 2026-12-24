#!/usr/bin/env bash
# Spustí emulátor s Androidem dané verze a v něm zkoušku: emulator.sh 34 zkouska.sh
set -euo pipefail
echo 'KERNEL=="kvm", GROUP="kvm", MODE="0666", OPTIONS+="static_node=kvm"' | sudo tee /etc/udev/rules.d/99-kvm.rules
sudo udevadm control --reload-rules && sudo udevadm trigger --name-match=kvm
export ANDROID_AVD_HOME="$HOME/.android/avd"; mkdir -p "$ANDROID_AVD_HOME"
export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$PATH"
O="system-images;android-$1;google_apis;x86_64"
sdkmanager emulator "$O" > /dev/null
echo no | avdmanager create avd -n t -k "$O" -d pixel_6 > /dev/null
(emulator -avd t -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader_indirect -memory 4096 > emulator.txt 2>&1 &)
nabehl(){ [ "$(timeout 5 adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; }
for i in $(seq 90); do nabehl && break; sleep 3; done
tail -5 emulator.txt; nabehl; sleep 8
bash "$2"
