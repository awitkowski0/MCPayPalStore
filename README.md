# PayPal Store

A server-side Minecraft mod for accepting PayPal payments via an in-game GUI. Supports Fabric and Forge (1.20.1).

## Features
- **Secure Payments**: Direct integration with PayPal REST API.
- **In-Game GUI**: Browse items, preview kits, and purchase ranks without leaving the game.
- **Rich Customization**:
    -   **Rich Text**: Descriptions support color codes (`&a`, `&l`) and multi-line formatting.
    -   **Custom Icons**: Set any item as an icon, including `CustomModelData` for texture packs.
    -   **Configurable Messages**: Translate and customize every chat message.
- **Robust Verification**: Uses polling (or webhooks) to verify payments even if the server is offline or behind a firewall.
- **Admin Tools**: Built-in commands to test rewards, reload config, and manage orders.
- **Developer API**: Hook into `StoreEvents` to trigger custom logic on payment completion.

## Liability Disclaimer
**IMPORTANT**: By using this mod, you acknowledge that:
1. The mod author is NOT responsible for any financial transactions, chargebacks, disputes, or losses incurred by using this software.
2. You are solely responsible for compliance with PayPal's Acceptable Use Policy and local laws.
3. Use of this mod in a production environment is AT YOUR OWN RISK.

## Configuration
The configuration file is located at `config/paypal_store.json`.

### Example Config
```json
{
  "clientId": "YOUR_CLIENT_ID",
  "clientSecret": "YOUR_CLIENT_SECRET",
  "sandbox": true,
  "brandName": "My Server Store",
  "landingPage": "BILLING",
  "softDescriptor": "PAYPAL *MCSTORE",
  "messages": {
    "orderCreated": "&bOrder #%id% created! &a[CLICK TO PAY]",
    "pollingWait": "&7Waiting for payment... (Checks every 5s)",
    "paymentSuccess": "&aPayment Successful! Processing rewards...",
    "paymentFailed": "&cError processing payment: %error%",
    "priceFormat": "&7Price: %price% %currency%",
    "clickToPreview": "&eRight-Click to Preview",
    "clickToBuy": "&aLeft-Click to Buy",
    "buyButton": "Buy for %price% %currency%",
    "backToShopButton": "Back to Shop"
  },
  "items": [
    {
      "id": "vip_rank",
      "name": "&6VIP Rank",
      "price": 10.00,
      "currency": "USD",
      "itemIcon": "minecraft:nether_star",
      "description": [
        "&7Unlock exclusive perks:",
        "&e- Flight",
        "&e- Special Kit"
      ],
      "previewItems": [
        "minecraft:diamond_sword{Enchantments:[{id:sharpness,lvl:5}]} count:1",
        "minecraft:golden_apple count:64"
      ],
      "commands": [
        "lp user %player% parent add vip",
        "give %player% diamond_sword 1"
      ]
    }
  ]
}
```

### Global Settings
- **brandName**: The name displayed at the top of the PayPal checkout page.
- **landingPage**: The initial PayPal page (`BILLING` for non-PayPal guest checkout, `LOGIN` for standard login).
- **softDescriptor**: The text appearing on the customer's credit card statement (max 22 chars).

### GUI Messages
- **Customization**: All messages support `&` color codes.
- **Hiding Messages**: Set any message (e.g., `clickToPreview`) to `""` (empty string) to completely hide it from the GUI.
- **backToShopButton**: Text for the button in the Preview menu returning to the main list.

### Item Configuration
-   **previewItems**: A list of items shown when right-clicking the shop item.
    -   **Auto-Sync**: If you use the **Kits** mod (Fabric), leave this empty and set the `kit` field. The mod will automatically read the kit file!
    -   **Manual**: If not using Kits mod, list items here manually.
    -   Format: `itemId` or `itemId{nbt} count:Amount`
    -   Example: `"minecraft:diamond_sword{Enchantments:[{id:sharpness,lvl:5}]} count:1"`
-   **commands**: List of commands to run upon purchase.
    -   Use `%player%` as a placeholder for the username.
    -   Example: `"lp user %player% parent add vip"` or `"kit give %player% starter"`

### Limited-time sales
Discounts that start and end by themselves. The store shows the old price struck through, the new one, and the time left.

```json
"sales": [
  {
    "name": "Winter Sale",
    "percentOff": 25,
    "starts": "2026-12-26T18:00",
    "ends": "2027-01-02T00:00",
    "items": ["vip_rank"]
  }
]
```

-   **starts** / **ends**: in the server's time zone, or with an offset (`2026-12-26T18:00-05:00`). Leave `starts` out to start now.
-   **items**: the item ids on sale. Leave it empty for the whole store.
-   When two sales cover an item, the bigger one counts; they do not add up.
-   Subscriptions and items with a `paymentUrl` keep their price, since it is set at PayPal.
-   `messages.salePriceFormat` and `messages.saleEnds` change the wording.

### Subscriptions
Set `"isSubscription": true` on an item to charge for it repeatedly through PayPal.
-   **interval** / **intervalCount**: how often to charge: `DAY`, `WEEK`, `MONTH` or `YEAR`, every *count* of them. Default: every month.
-   **commands**: run when the subscription starts and again on every renewal.
-   **expiryCommands**: run when the paid period ends. Without them a player keeps the perks after they stop paying.
    -   Example: `"lp user %player% parent remove vip"`

```json
{
  "id": "vip_monthly",
  "name": "&6VIP &7(Monthly)",
  "price": 5.00,
  "currency": "USD",
  "isSubscription": true,
  "interval": "MONTH",
  "intervalCount": 1,
  "commands": ["lp user %player% parent add vip"],
  "expiryCommands": ["lp user %player% parent remove vip"]
}
```

To open with a different price for the first period, add an `intro`. This one costs 30 for 3 months, then 5 every month:

```json
"intro": { "price": 30.00, "interval": "MONTH", "intervalCount": 3 },
"perks": "vip",
"availableUntil": "2027-02-25T23:59-05:00"
```

-   **intro**: once per player.
-   **perks**: give items with the same perks the same word here, such as a monthly and a 3-month one. A player can then pay for
    only one of them, and keeps the perks while either is paid.
-   **availableUntil**: works on any item. It leaves the store at that time, written like a sale's dates. Keep the item in the
    config afterwards: its subscribers' renewals and expiry commands are read from it.

PayPal is asked about every subscription once an hour. A cancelled one keeps its perks to the end of the paid period. A late
payment gets 3 days before the perks end, and brings them back if it clears after that. Changing the price or interval makes a
new PayPal plan for new subscribers; existing ones keep paying the old price.

## Commands
### Player
- `/buy`: Opens the main shop GUI. (Previously `/shop` - renamed to avoid colliding with the server's admin shop, which now lives at `/shop`. Each shop's GUI has a button linking to the other.)

### Admin (OP)
- `/buy reload`: Reloads the configuration file from disk.
- `/buy sale start <percent> <duration> <itemId|all> [name]`: Starts a sale now, for example `/buy sale start 25 2d all Winter Sale`.
- `/buy sale list`: Lists running and coming sales.
- `/buy sale stop`: Ends the running sales.
- `/buy test <itemId>`: Simulates a purchase for the sender (triggers rewards without payment).
- `/buy give <player> <itemId>`: Forces a purchase logic for a specific player.
- `/paypal complete-test <orderId>`: Manually completes a pending order (useful if PayPal callback fails).

## Developer API
You can listen to store events using the `StoreEvents` class.

```java
import bond.thematic.paypalstore.api.StoreEvents;

StoreEvents.PAYMENT_COMPLETED.register((player, orderId) -> {
    if (player != null) {
        player.sendSystemMessage(Component.literal("Thanks for your support!"));
    }
});
```

## Setup
1.  **PayPal Developer Account**:
    -   Go to the [PayPal Developer Dashboard](https://developer.paypal.com/) and log in (or create an account).
    -   Navigate to **Apps & Credentials**.
    -   Toggle to **Live** (for real payments) or **Sandbox** (for testing).

2.  **Create App**:
    -   Click **Create App**.
    -   Enter an App Name (e.g., "Minecraft Store").
    -   Click **Create App**.

3.  **Get Credentials**:
    -   Copy the **Client ID**.
    -   Click **Show** under "Secret" and copy the **Secret**.

4.  **Configure Mod**:
    -   Open `config/paypal_store.json`.
    -   Paste the `clientId` and `clientSecret`.
    -   Set `sandbox` to `false` if using Live credentials.
    -   Restart the server or run `/shop reload`.
