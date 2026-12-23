
#!/usr/bin/env python3

import argparse
import json
import re
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import parse_qs, urlsplit


class CheckoutHandler(BaseHTTPRequestHandler):

    def log_message(self, fmt, *args):
        print("[Checkout Bridge] " + (fmt % args))

    def send_text(self, status, message):
        body = message.encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "text/plain; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        parsed = urlsplit(self.path)

        if parsed.path == "/health":
            self.send_text(200, "OK")
            return

        if parsed.path != "/":
            self.send_error(404)
            return

        params = parse_qs(parsed.query)

        key_id = params.get("keyId", [""])[0]
        order_id = params.get("orderId", [""])[0]
        currency = params.get("currency", [""])[0]
        amount_text = params.get("amount", [""])[0]

        if not re.fullmatch(r"rzp_test_[A-Za-z0-9]+", key_id):
            self.send_error(400, "Invalid Razorpay test Key ID")
            return

        if not re.fullmatch(r"order_[A-Za-z0-9]+", order_id):
            self.send_error(400, "Invalid Razorpay order ID")
            return

        if not re.fullmatch(r"[A-Z]{3}", currency):
            self.send_error(400, "Invalid currency")
            return

        if not amount_text.isdigit() or int(amount_text) <= 0:
            self.send_error(400, "Invalid amount")
            return

        # JSON encoding safely embeds these values in JavaScript.
        key_js = json.dumps(key_id)
        order_js = json.dumps(order_id)
        currency_js = json.dumps(currency)
        amount_js = int(amount_text)

        page = f"""<!DOCTYPE html>
<html>
<head>
    <meta charset="UTF-8">
    <title>RideX - Razorpay Test Checkout</title>
    <script src="https://checkout.razorpay.com/v1/checkout.js"></script>
</head>
<body>
    <h2>RideX Test Payment</h2>
    <p>Order: {order_id}</p>
    <p>Amount: {currency} {amount_js / 100:.2f}</p>
    <p>Complete the payment in Razorpay Checkout.</p>
    <p id="status">Opening checkout...</p>

    <script>
        let completed = false;

        async function sendResult(data) {{
            try {{
                const response = await fetch("/result", {{
                    method: "POST",
                    headers: {{
                        "Content-Type": "application/json"
                    }},
                    body: JSON.stringify(data)
                }});

                if (!response.ok) {{
                    throw new Error("Unable to send checkout result");
                }}

                return true;
            }} catch (error) {{
                document.getElementById("status").innerText =
                    "Could not send result to local test script: " + error;
                return false;
            }}
        }}

        const options = {{
            key: {key_js},
            amount: {amount_js},
            currency: {currency_js},
            name: "RideX",
            description: "Ride payment",
            order_id: {order_js},

            handler: async function (response) {{
                completed = true;

                document.getElementById("status").innerText =
                    "Payment completed. Sending checkout response to test script...";

                const sent = await sendResult(response);

                if (sent) {{
                    document.getElementById("status").innerText =
                        "Checkout response received. Return to your terminal.";
                }}
            }},

            modal: {{
                ondismiss: function () {{
                    if (!completed) {{
                        sendResult({{
                            checkoutStatus: "DISMISSED"
                        }});
                    }}
                }}
            }}
        }};

        if (typeof Razorpay === "undefined") {{
            document.getElementById("status").innerText =
                "Could not load Razorpay Checkout. Check your internet connection.";
        }} else {{
            const checkout = new Razorpay(options);

            checkout.on("payment.failed", function (response) {{
                document.getElementById("status").innerText =
                    "Payment failed: " +
                    (response.error.description || "Please try again.");
            }});

            checkout.open();
        }}
    </script>
</body>
</html>
"""

        body = page.encode("utf-8")

        self.send_response(200)
        self.send_header("Content-Type", "text/html; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_POST(self):
        if urlsplit(self.path).path != "/result":
            self.send_error(404)
            return

        try:
            length = int(self.headers.get("Content-Length", "0"))

            if length <= 0 or length > 65536:
                self.send_error(400, "Invalid request size")
                return

            payload = json.loads(self.rfile.read(length))

            if not isinstance(payload, dict):
                self.send_error(400, "Invalid checkout response")
                return

            if payload.get("checkoutStatus") != "DISMISSED":
                required = (
                    "razorpay_payment_id",
                    "razorpay_order_id",
                    "razorpay_signature",
                )

                if not all(
                    isinstance(payload.get(key), str) and payload[key]
                    for key in required
                ):
                    self.send_error(400, "Incomplete Razorpay response")
                    return

            result_file = self.server.result_file

            result_file.write_text(
                json.dumps(payload, indent=2),
                encoding="utf-8",
            )

            self.send_text(200, "Checkout response saved.")

        except (ValueError, json.JSONDecodeError):
            self.send_error(400, "Invalid JSON")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--port", type=int, default=8765)
    parser.add_argument("--result-file", required=True)
    args = parser.parse_args()

    server = ThreadingHTTPServer(
        ("127.0.0.1", args.port),
        CheckoutHandler,
    )

    server.result_file = Path(args.result_file)

    print(
        f"Checkout bridge running at http://127.0.0.1:{args.port}",
        flush=True,
    )

    server.serve_forever()


if __name__ == "__main__":
    main()
