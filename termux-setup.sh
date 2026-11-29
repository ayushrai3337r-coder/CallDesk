#!/data/data/com.termux/files/usr/bin/bash
# Run once inside Termux:  bash termux-setup.sh
set -e
pkg update -y && pkg upgrade -y
pkg install -y git gh unzip
git config --global user.name "Ayush"
git config --global user.email "your-email@example.com"
git init -b main 2>/dev/null || true
git add .
git commit -m "CallDesk first build" || true
gh auth login
gh repo create calldesk --private --source=. --push
echo "Pushed. GitHub Actions is now building your APK."
echo "Watch:    gh run watch"
echo "Download: termux-setup-storage; gh run download -n CallDesk-apk -D ~/storage/downloads"
