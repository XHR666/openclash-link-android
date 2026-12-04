# Changelog

## 1.1.0 — device-list UI and safe add flow

- New launch screen: paired devices, status probe, last-connected time.
- Add/edit device requires a live controller + LeakGuard validation before save.
- Control screen is now entered from a device card; includes back navigation.
- Status bar / display-cutout / navigation-bar insets handled explicitly.
- Dark card UI with segmented mode controls and consistent design tokens.

## 1.0.0 — initial implementation

- Android controller for OpenClash / Mihomo external controller.
- Proxy group/node switching with explicit confirmation.
- Rule / Global / Direct mode and OpenClash quick settings.
- One-shot “test every selectable node” on app launch; display only, no
  automatic node switching.
- Optional foreground notification with up/down speed, state, and actions.
- LeakGuard router companion: periodic egress IP / DNS observation, LAN-wide
  nftables fail-closed, allow/block control, dry-run mode.
- Signed release build; unit tests for node filtering.

Not verified yet: device installation, router deployment, live nftables
blocking. These require the user's explicit test approval.
