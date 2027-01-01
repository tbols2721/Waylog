#!/usr/bin/env bash
# Host-only, no Android SDK, no app/device or real location data.
set -euo pipefail
root="$(cd "$(dirname "$0")/.." && pwd)"
tmp="$(mktemp -d)";trap 'rm -rf "$tmp"' EXIT
cat >"$tmp/Check.java" <<'JAVA'
package app.waylog.tracker;
public final class Check {
 public static void main(String[] args){
  int n=0;
  for(int b:new int[]{FlightDeckPalette.SURFACE,FlightDeckPalette.BACKGROUND,FlightDeckPalette.RAISED}){
   for(int f:new int[]{FlightDeckPalette.INK,FlightDeckPalette.MUTED,FlightDeckPalette.ACCENT,FlightDeckPalette.RED,FlightDeckPalette.STATUS_GREEN,FlightDeckPalette.SPEED_BLUE,FlightDeckPalette.AMBER}){
    double c=FlightDeckPalette.contrast(f,b);if(c<4.5)throw new AssertionError("text contrast "+Integer.toHexString(f)+" "+Integer.toHexString(b)+" "+c);n++;
   }
   if(FlightDeckPalette.contrast(FlightDeckPalette.RULE,b)<3)throw new AssertionError("control boundary contrast");n++;
  }
  for(int f:new int[]{FlightDeckPalette.ACCENT,FlightDeckPalette.RED}){if(FlightDeckPalette.contrast(FlightDeckPalette.SURFACE,f)<4.5)throw new AssertionError("button contrast");n++;}
  float[] m=FlightDeckPalette.streets();
  if(m.length!=20||m[0]>=0||m[6]>=0||m[12]>=0||m[18]!=1)throw new AssertionError("street mapping");n++;
  System.out.println(n+" Flight Deck palette contrast and visual-only transform assertions passed");
 }
}
JAVA
javac -d "$tmp" "$root/app/src/main/java/app/waylog/tracker/FlightDeckPalette.java" "$tmp/Check.java"
java -cp "$tmp" app.waylog.tracker.Check
