package com.essage.core.intelligence

import com.essage.core.intelligence.MessageCategory.Alert
import com.essage.core.intelligence.MessageCategory.Delivery
import com.essage.core.intelligence.MessageCategory.Otp
import com.essage.core.intelligence.MessageCategory.Personal
import com.essage.core.intelligence.MessageCategory.Promotion
import com.essage.core.intelligence.MessageCategory.Spam
import com.essage.core.intelligence.MessageCategory.Transaction

/** Realistic (but invented) SMS bodies with the category a user would expect. */
object CategoryCorpus {

    data class Sample(
        val body: String,
        val sender: String?,
        val expected: MessageCategory,
        val contact: Boolean = false,
    ) {
        fun input() = MessageInput(body, sender, senderIsContact = contact)
    }

    private fun s(body: String, sender: String?, expected: MessageCategory, contact: Boolean = false) =
        Sample(body, sender, expected, contact)

    val samples: List<Sample> = listOf(
        // ---------------------------------------------------------------- OTP
        s("Your verification code is 482913. Do not share it with anyone.", "Google", Otp),
        s("G-582012 is your Google verification code.", "22000", Otp),
        s("رمز پویا: ۴۸۲۹۱۳\nمبلغ: ۱۲,۵۰۰,۰۰۰ ریال\nبانک ملت", "98700717", Otp),
        s("کد تایید شما: ۵۵۸۱۲۰\nدیجی کالا", "+9810000123", Otp),
        s("Your Uber code: 4821. Never share this code.", "Uber", Otp),
        s("OTP for txn of INR 2,499.00 at AMAZON on card ending 4402 is 739018. Valid for 10 mins.", "VM-HDFCBK", Otp),
        s("Your WhatsApp code: 123-456", "+14155550100", Otp, contact = true),
        s("رمز یکبار مصرف خرید به مبلغ ۲۵۰,۰۰۰ ریال از فروشگاه نمونه: ۹۰۴۱۷۲", "BankSaman", Otp),
        s("Your Amazon OTP is 556677", "AMAZON", Otp),
        s("کد ورود شما به اسنپ: ۴۴۱۹", "+9850001234", Otp),
        s("Use 739201 to sign in to your Microsoft account.", "Microsoft", Otp),

        // ---------------------------------------------------------------- Transaction
        s("Your a/c XX1234 debited for Rs 1,500.00 on 12-10-26 at AMAZON. Avl bal Rs 23,400.50", "VM-SBIINB", Transaction),
        s("Chase: You made a \$45.20 debit card transaction with STARBUCKS on card ending 1234.", "24273", Transaction),
        s("Bank of America: A deposit of \$1,250.00 was credited to your account ending in 5678.", "73981", Transaction),
        s("بانک ملت\nحساب: 1234**\nبرداشت: 500,000\nمانده: 12,000,000\n1403/05/12-14:22", "98700717", Transaction),
        s("واریز: ۲,۰۰۰,۰۰۰ ریال\nبه حساب ۰۱۰۱۲۳۴۵۶۷۰۰۱\nمانده: ۱۵,۲۳۰,۰۰۰\nبانک ملی", "BankMelli", Transaction),
        s("خرید از فروشگاه رفاه\nمبلغ: ۸۵۰,۰۰۰ ریال\nکارت ۶۰۳۷***۱۲۳۴\nموجودی: ۳,۲۰۰,۰۰۰", "+983000123456", Transaction),
        s("انتقال وجه\nاز حساب 849-800-1234567-1\nمبلغ 1,000,000 ریال\nشماره پیگیری: 123456", "BankSaman", Transaction),
        s("PayPal: You sent \$25.00 USD to John Smith.", "729725", Transaction),
        s("Your payment of \$89.99 to Netflix was successful.", "NETFLIX", Transaction),
        s("Venmo: Sarah paid you \$30.00 for pizza", "86753", Transaction),
        s("Your card ending 4402 was charged €12.50 at SPOTIFY", "Revolut", Transaction),
        s("Withdrawal of \$200.00 from ATM at 5th Ave. Balance: \$1,034.22", "33733", Transaction),
        s("تم خصم 150.00 ريال من بطاقتك المنتهية 4455 لدى كارفور. الرصيد المتاح 2,300.00", "AlRajhiBank", Transaction),
        s("بانک پاسارگاد\nبستانکار: ۱۲,۰۰۰,۰۰۰\nمانده: ۴۵,۶۰۰,۰۰۰\n۱۴۰۳/۰۶/۰۱", "BankPasargad", Transaction),
        s("Refund of \$19.99 has been processed to your card ending 8899.", "AMAZON", Transaction),
        s("کارت ۶۰۳۷۹۹۷۵***۴۴۲۱\nبرداشت ۳۵۰,۰۰۰\n۱۴۰۳/۰۷/۰۲ ۱۸:۴۰\nمانده ۹,۸۷۰,۰۰۰", "+9820001234", Transaction),
        s("Zelle: You received \$150.00 from MIKE JONES. Ref 8842.", "Wells Fargo", Transaction),

        // ---------------------------------------------------------------- Delivery
        s("UPS: Your package 1Z999AA10123456784 is out for delivery today.", "UPS", Delivery),
        s("USPS: Your item was delivered in or at the mailbox at 2:15 pm on October 10, 2026 in BROOKLYN, NY 11201.", "28777", Delivery),
        s("Your Amazon order #112-3456789-1234567 has shipped and will arrive Tuesday. Track at https://amzn.to/3xYz", "AMAZON", Delivery),
        s("FedEx: Shipment 123456789012 scheduled for delivery tomorrow by 8pm.", "FedEx", Delivery),
        s("DHL Express: your shipment 1234567890 is in transit. Track: dhl.com/track", "DHL", Delivery),
        s("مرسوله شما با کد رهگیری ۱۲۳۴۵۶۷۸۹۰۱۲۳۴۵۶۷۸۹۰۱۲۳۴ تحویل اداره پست شد.", "IranPost", Delivery),
        s("سفارش شما ارسال شد. کد رهگیری: 7843920148. دیجی کالا", "+9850001234", Delivery),
        s("پیک دیجی‌کالا امروز بین ساعت ۱۴ تا ۱۷ سفارش شما را تحویل می‌دهد.", "Digikala", Delivery),
        s("Your DoorDash order is on its way! Driver Mike will arrive in 10 min.", "DoorDash", Delivery),
        s("Royal Mail: We tried to deliver your parcel today. Book a redelivery at royalmail.com/redelivery", "RoyalMail", Delivery),
        s("تیپاکس: بسته شما به مقصد رسید و آماده تحویل است.", "Tipax", Delivery),
        s("Your package from Shein has been dispatched. Tracking number: LX123456789CN", "SHEIN", Delivery),
        s("Your parcel is ready for collection at the Post Office, 12 High St.", "ParcelForce", Delivery),

        // ---------------------------------------------------------------- Promotion
        s("Flash sale! 40% off everything this weekend only. Shop now: https://shop.example.com Reply STOP to opt out", "72345", Promotion),
        s("Use code SAVE20 for 20% off your next order. Ends tonight! Txt STOP to end", "Nike", Promotion),
        s("جشنواره تخفیف پاییزه! تا ۵۰٪ تخفیف روی همه محصولات. digikala.com لغو۱۱", "+983000555", Promotion),
        s("بسته اینترنت ۱۰ گیگ فقط ۵۰ هزار تومان! کد ۱*۵۵۵*۵# را شماره گیری کنید", "Irancell", Promotion),
        s("Hi Sara! Starbucks Rewards: double points on all drinks today. Unsubscribe: sbux.co/u", "Starbucks", Promotion),
        s("Get 5% cashback on all purchases with your card this month! T&C apply.", "HDFCBK", Promotion),
        s("کد تخفیف ویژه شما: OFF30 - ۳۰٪ تخفیف تا پایان هفته. اسنپ فود", "SnappFood", Promotion),
        s("Black Friday deals are here! Up to 70% off TVs. Don't miss out. bestbuy.com", "BestBuy", Promotion),
        s("Congratulations! You've been selected for our VIP membership with exclusive offers. Reply STOP to unsubscribe", "Sephora", Promotion),
        s("Last chance: free shipping on orders over \$50 ends at midnight.", "OldNavy", Promotion),
        s("فروش ویژه یلدا با تخفیف ۴۰ درصد در فروشگاه افق کوروش. لغو 11", "+9820004567", Promotion),
        s("عضویت رایگان در باشگاه مشتریان و دریافت هدیه ویژه! انصراف: ارسال عدد ۱", "+9850002", Promotion),
        s("عرض خاص: خصم 30% على جميع المنتجات. تسوق الآن", "Noon", Promotion),
        s("Your Spotify Premium deal: get 3 months for \$0. Offer ends soon.", "Spotify", Promotion),
        s("Win big this weekend! Use promo code WEEKEND25 at checkout. Msg&data rates may apply.", "55512", Promotion),

        // ---------------------------------------------------------------- Alert
        s("Reminder: Your appointment with Dr. Smith is tomorrow at 3:30 PM. Reply C to confirm.", "45678", Alert),
        s("Your password was changed. If this wasn't you, contact support.", "Google", Alert),
        s("PG&E: Planned power outage in your area on Oct 14 from 9am to 3pm.", "PGE", Alert),
        s("مشترک گرامی، قبض برق شما به مبلغ ۲۵۰,۰۰۰ ریال صادر شد. مهلت پرداخت: ۱۴۰۳/۰۷/۲۰", "Tavanir", Alert),
        s("نوبت شما در کلینیک دندانپزشکی فردا ساعت ۱۰ صبح ثبت شد.", "+9830001234", Alert),
        s("Your flight UA 123 to SFO is delayed. New departure 6:45 PM, gate B12.", "United", Alert),
        s("Your Netflix subscription will renew on Oct 20.", "NETFLIX", Alert),
        s("هشدار: ورود به حساب کاربری شما از دستگاه جدید انجام شد.", "Bale", Alert),
        s("School closed tomorrow due to snow storm. Stay safe.", "SchoolDist", Alert),
        s("Your prescription is ready for pickup at CVS Pharmacy, 123 Main St.", "CVS", Alert),
        s("سررسید قسط وام شما ۱۴۰۳/۰۸/۰۵ است. لطفا نسبت به پرداخت اقدام فرمایید.", "BankMellat", Alert),
        s("Weather alert: Severe thunderstorm warning in your area until 9 PM.", "NWS", Alert),
        s("Welcome to Verizon! Your service is now active.", "VZW", Alert),
        s("اطلاعیه: آب منطقه شما فردا از ساعت ۸ تا ۱۴ قطع خواهد بود.", "AbfaTehran", Alert),

        // ---------------------------------------------------------------- Spam
        s("USPS: Your package is on hold due to an incomplete address. Update here: https://usps-redelivery.xyz/track", "+12345678901", Spam),
        s("Congratulations! You've won a \$1000 Walmart gift card. Claim now: bit.ly/3abcXyz", "+447700900123", Spam),
        s("Your Chase account has been suspended due to unusual activity. Verify your account at http://chase-secure-login.com", "+15551234567", Spam),
        s("ابلاغیه الکترونیک جدید برای شما صادر شد. جهت مشاهده کلیک کنید: adliran-sana.site", "+989121234567", Spam),
        s("شما برنده جایزه ۵۰ میلیون تومانی قرعه کشی همراه اول شدید! برای دریافت وارد لینک شوید: b2n.ir/x7k2", "+989351234567", Spam),
        s("FINAL NOTICE: Unpaid toll balance of \$4.15. Pay within 24 hours to avoid fees: ezpass-toll.top/pay", "+16195550147", Spam),
        s("Apple ID: your account has been locked. Confirm your identity at http://192.168.10.5/apple", "+14445556666", Spam),
        s("Earn \$500 a day working from home! Guaranteed income. Click here: tinyurl.com/earnfast", "+19998887777", Spam),
        s("یارانه جدید برای خانوار شما واریز شد. جهت دریافت روی لینک زیر کلیک کنید yaraneh-ir.online", "+989011112222", Spam),
        s("مبروك! لقد ربحت جائزة قيمتها 10000 درهم. اضغط هنا للمطالبة: bit.ly/win-uae", "+971501234567", Spam),
        s("Dear customer, your Netflix payment failed. Update your payment details: netflix-billing-update.com", "+18005550000", Spam),
        s("سهام عدالت شما آزاد شد. برای دریافت سود فوری کلیک کنید: sahamedalat-pay.xyz", "+989191234567", Spam),
        s("You have been selected as our lucky winner! Call 1-900-555-0199 to claim your prize now!!", "+12025550123", Spam),

        // ---------------------------------------------------------------- Personal (incl. tricky negatives)
        s("Hey, are we still on for dinner tomorrow at 7?", "+14155550123", Personal),
        s("Can you send me the \$50 you owe me? lol", "+14155550123", Personal),
        s("I'm at room 1234, floor 5. Come up when you get here", "+14155550124", Personal),
        s("سلام خوبی؟ فردا ساعت ۵ میای کافه؟", "+989121112233", Personal),
        s("مامان جان من رسیدم خونه", "+989121112234", Personal),
        s("Meet me at 221B Baker Street at 4pm", "+447700900456", Personal),
        s("My new number is 0912 345 6789, save it", "+989351112233", Personal),
        s("Happy birthday! 🎉 Hope you have an amazing day", "+14155550199", Personal),
        s("I paid the rent, \$1200, can you transfer your half?", "+14155550111", Personal),
        s("Did you get the package I sent you?", "+14155550112", Personal),
        s("Check out this sale at Zara, 50% off everything!", "+14155550113", Personal, contact = true),
        s("Won the lottery lol, just kidding. Call me", "+14155550114", Personal, contact = true),
        s("داداش ۲۰۰ تومن بهم قرض بده فردا میدم", "+989121234000", Personal),
        s("The meeting moved to 3:30, room B", null, Personal),
        s("lol ok see you at 8", "+14155550115", Personal),
        s("Where are you? We're waiting at the gate", "+14155550116", Personal),
        s("عزیزم کجایی؟ منتظرتم", "+989121234001", Personal),
        s("Flight lands at 6:40, terminal 2. Can you pick me up?", "+14155550117", Personal),
        s("bought 2 tickets for 45 each, venmo me when you can", "+14155550118", Personal),
        s("قیمت ماشین ۸۵۰ میلیون شد، به نظرت بخریم؟", "+989121234002", Personal),
    )
}
