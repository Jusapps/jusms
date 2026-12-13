package org.jusapps.jusms.classify

/** Made-up SMS from around the world: (sender, body, is a contact, expected category). */
object GlobalSamples {
    data class Sample(val sender: String, val body: String, val contact: Boolean, val expected: String)

    val all = listOf(
        // OTP
        Sample("VM-HDFCBK", "482913 is your OTP for login. Do not share it with anyone.", false, "OTP"),
        Sample("Uber", "Your Uber code: 4821. Never share this code.", false, "OTP"),
        Sample("Google", "G-583920 es tu código de verificación de Google.", false, "OTP"),
        Sample("NUBANK", "Seu código de verificação: 123456", false, "OTP"),
        Sample("Taobao", "【淘宝】验证码 482913，5分钟内有效，请勿泄露。", false, "OTP"),
        Sample("KAKAO", "[인증번호 482913] 본인확인을 위해 입력해주세요.", false, "OTP"),
        Sample("SBERBANK", "Ваш код подтверждения: 4821. Никому не сообщайте.", false, "OTP"),
        Sample("AX-ICICIB", "Your OTP for transaction of INR 5,000.00 at AMAZON is 482913. Valid for 10 min.", false, "OTP"),
        // Transactions
        Sample("AX-HDFCBK-S", "INR 2,500.00 debited from A/c XX1234 on 05-12-26 to VPA abc@okaxis. UPI Ref 123456789012. Not you? Call 18002586161. Never share your OTP.", false, "Transactions"),
        Sample("24273", "Chase: You made a \$45.20 transaction with AMAZON on your card ending 1234.", false, "Transactions"),
        Sample("MPESA", "QLK7H2 Confirmed. Ksh1,500.00 sent to JOHN DOE 0712345678 on 5/12/26 at 3:40 PM. New M-PESA balance is Ksh2,300.00.", false, "Transactions"),
        Sample("29292", "Pix recebido: R\$ 150,00 de MARIA SILVA. Saldo disponível R\$ 1.240,00", false, "Transactions"),
        Sample("BANCOCHILE", "Compra aprobada por \$ 12.500 en SUPERMERCADO LIDER con tarjeta ****1234.", false, "Transactions"),
        Sample("900", "Списание 1 250 ₽. Карта *1234. Баланс 15 300 ₽", false, "Transactions"),
        Sample("ALRAJHI", "تم خصم 250.00 ريال من حسابك رقم ***1234 لدى متجر نون", false, "Transactions"),
        // Bills
        Sample("8900", "Verizon: Your bill of \$85.40 is due on Dec 15. Pay at vzw.com/pay", false, "Bills"),
        Sample("ORANGE", "Votre facture de 45,90 € est disponible. Échéance le 15/12.", false, "Bills"),
        Sample("JM-JIOPAY-S", "Your Jio plan expires on 10-Dec-26. Recharge now with Rs 349 to continue enjoying services.", false, "Bills"),
        // Deliveries
        Sample("AMAZON", "Your Amazon package with 3 items will be delivered today by 9 PM.", false, "Deliveries"),
        Sample("DHL", "Ihr Paket 00340434 wurde zugestellt.", false, "Deliveries"),
        // Promotions
        Sample("ZARA", "Flash sale! 50% off everything this weekend. Shop now at zara.com. Reply STOP to opt out", false, "Promotions"),
        Sample("TIENDA", "¡Oferta! 30% de descuento en tu próxima compra. Responde BAJA al 555 para no recibir más.", false, "Promotions"),
        Sample("VM-PAYTMB-P", "Get Rs 500 cashback on UPI payments above Rs 2000. T&C apply.", false, "Promotions"),
        // Spam
        Sample("+12345678901", "USPS: Your package is on hold due to an incomplete address. Update here: usps-redelivery.top/abc", false, "Spam"),
        Sample("+639171234567", "E-ZPass: You have an unpaid toll balance of \$6.99. Pay now to avoid fees: ezpass-pay.xyz/x", false, "Spam"),
        Sample("+447700900123", "Hi Mum, this is my new number. Can you text me on WhatsApp?", false, "Spam"),
        // Personal
        Sample("+14155550123", "Hey, are we still on for dinner tonight?", true, "Personal"),
        Sample("+919876543210", "Reached home, call you in 10 min", false, "Personal"),
        // Updates
        Sample("CLINIC", "Your appointment with Dr. Smith is confirmed for Tue 10 Dec at 3 PM.", false, "Updates"),
    )
}
