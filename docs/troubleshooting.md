# Connection Troubleshooting

Use this guide when **SuitLink Companion** cannot reach Star Citizen 5.0 LIVE or when **SuitLink HUD** on the watch shows **PHONE OFFLINE** or **BRIDGE STOPPED**.

Back to [README](../README.md) · See also [Sensors & Complications](sensors-and-complications.md).

## Quick Checklist

1. Star Citizen 5.0 LIVE is running and loaded (menu or in-game).
2. In **Options > Comms, FOIP, VR & Head Tracking**:
   - **Game Telemetry:** `Yes`
   - **Local Services Access:** `External` (`grpc.client.server.external = 1`)
   - **Game Telemetry Actions:** `No`
3. Your phone and gaming PC are on the same private Wi-Fi/LAN subnet (or connected through the same VPN).
4. Windows Defender Firewall allows inbound **TCP port `2942`** on the **Private** profile.
5. The Game Telemetry Passphrase in the phone app matches the in-game passphrase **including hyphens**.
6. **Start Bridge** is active on the phone app.

## 1. Verify Star Citizen Is Listening Externally

Open **Command Prompt** or **PowerShell** on your gaming PC and run:

```powershell
netstat -ano | findstr :2942
```

Check the local address column:

- **`127.0.0.1:2942`** — Star Citizen is bound to **Local** only. Open **Options > Comms, FOIP, VR & Head Tracking** and change **Local Services Access** to **External**. Restart the game if the address stays `127.0.0.1:2942`.
- **`0.0.0.0:2942`** or **`[::]:2942`** — Star Citizen is ready for LAN connections from your phone.

## 2. Find the Right PC IP Address

You can tap **Scan LAN** inside the **Connect PC** dialog on the phone app to find your PC automatically on the active Wi-Fi or Ethernet subnet.

To check the address manually on Windows, run:

```powershell
ipconfig
```

Use the **IPv4 Address** under your active Ethernet or Wi-Fi adapter (usually `192.168.x.x` or `10.x.x.x`).

Skip virtual adapters:

- `vEthernet (Default Switch)`
- `vEthernet (WSL (Hyper-V firewall))`

## 3. Set Windows Network Profile to Private

Windows blocks most inbound LAN rules when your connection is set to **Public**.

1. Open **Settings > Network & internet**.
2. Open your active **Ethernet** or **Wi-Fi** connection.
3. Set **Network profile type** to **Private network**.

## 4. Allow TCP Port 2942 in Windows Defender Firewall

### Option A: Windows Security GUI

1. Open **Windows Security > Firewall & network protection > Advanced settings**.
2. Select **Inbound Rules > New Rule...**.
3. Choose **Port** > **TCP** > **Specific local ports:** `2942`.
4. Choose **Allow the connection**.
5. Select **Private** (leave **Public** unchecked).
6. Name the rule `SuitLink SC Telemetry (TCP 2942)` and click **Finish**.

### Option B: Elevated PowerShell

Run **PowerShell as Administrator**:

```powershell
New-NetFirewallRule -DisplayName "SuitLink SC Telemetry (TCP 2942)" `
  -Direction Inbound `
  -Action Allow `
  -Protocol TCP `
  -LocalPort 2942 `
  -Profile Private
```

## 5. Check Router Isolation and VPNs

If **Test Connection** still times out even with `0.0.0.0:2942` and the firewall rule active:

- **AP / Client Isolation:** Open your router admin page and disable **AP Isolation**, **Client Isolation**, or **Wireless Isolation** on your main Wi-Fi network. (These settings block Wi-Fi phones from reaching wired PCs on the same router.)
- **Guest Wi-Fi:** Connect your phone to your primary LAN Wi-Fi instead of a Guest network.
- **VPNs on phone or PC:** Disconnect commercial VPNs or enable LAN access / split-tunneling so local subnet traffic stays on your LAN.
- **Remote VPN (Tailscale):** SuitLink accepts Tailscale CGNAT addresses (`100.64.0.0/10`) and `.ts.net` hostnames. **Scan LAN** scans only the active Wi-Fi/Ethernet subnet, so enter your Tailscale IP or `.ts.net` name manually.

## 6. Passphrase Formatting and Auth Errors

- Copy the Game Telemetry Passphrase **including the hyphens** (for example, `salvo-otter-scout`). Do not replace hyphens with spaces.
- If the phone app shows **Auth failed: check Game Telemetry Passphrase**, SuitLink stops automatic retries. Update the passphrase, wait at least **2 seconds**, and tap **Test Connection** or **Start Bridge**.
- Keep **Game Telemetry Actions** set to **No** in Star Citizen. SuitLink is read-only.

## 7. Watch Shows `PHONE OFFLINE` or `BRIDGE STOPPED`

- **`PHONE OFFLINE`:** Confirm the watch and phone are paired and connected over Bluetooth in the official Wear OS, Pixel Watch, or Galaxy Wearable app.
- **Matching signing certificate:** Both `phone-app` and `wear-app` must be installed from the same signing key for Wear OS Data Layer messages to sync. Install the matching `-sideload.apk` pair on both devices.
- **`BRIDGE STOPPED`:** Open **SuitLink** on your phone and tap **Start Bridge**. On Android 13 or later, allow the notification permission so the foreground bridge service can stay running.
- **Stale state after editing PC settings:** Tap **Stop Bridge**, wait 1 second, then tap **Start Bridge** to refresh the link.

## 8. When **Scan LAN** Finds Nothing

- **Scan LAN** checks only the phone's active Wi-Fi or Ethernet IPv4 subnet (clamped to `/24` or smaller) and sends an unauthenticated HTTP/2 preface (`SETTINGS` frame). It sends no credentials and sends no gRPC RPC calls.
- Make sure Star Citizen is running with `0.0.0.0:2942` (Section 1), Windows Firewall allows TCP `2942` (Section 4), and AP/Client Isolation is off (Section 5).
- If your phone and PC are on different subnets or VLANs, enter the PC's private IPv4 address or hostname manually and tap **Test Connection**.
