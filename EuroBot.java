import java.net.*;
import java.io.*;
import com.sun.net.httpserver.*;

public class EuroBot {
    static String BOT_TOKEN = System.getenv("BOT_TOKEN");
    static String CHAT_ID = System.getenv("CHAT_ID");

    // --- AERODROME EURO (REDE BASE - DEXSCREENER) ---
    static String PAIR_AERODROME = "0xe846373c1a92b167b4e9cd5d8e4d6b1db9e90ec7";
    static double EURO_AERO_MIN = Double.parseDouble(System.getenv().getOrDefault("EURO_AERO_MIN", "1.07896"));
    static double EURO_AERO_MAX = Double.parseDouble(System.getenv().getOrDefault("EURO_AERO_MAX", "1.09596"));
    static boolean jaAlertouEuroAero = false;

    // --- CONFIRMAÇÃO DE 4 HORAS PARA O EURO ---
    static long pendenteAeroInicio = 0;
    static String pendenteAeroDir = "";
    static final long TEMPO_CONFIRMACAO = 4L * 60 * 60 * 1000; // 4 horas

    // --- ALVO TP1 DA BNB (HYPERLIQUID) ---
    static double BNB_TP1 = Double.parseDouble(System.getenv().getOrDefault("BNB_TP1", "0"));
    static boolean jaAlertouBNB = false;

    public static void main(String[] args) throws Exception {
        int port = Integer.parseInt(System.getenv().getOrDefault("PORT", "10000"));
        HttpServer s = HttpServer.create(new InetSocketAddress(port), 0);
        s.createContext("/", e -> {
            try {
                String r = "OK NUVEM BR - EURO BASE (4H) + BNB TP1";
                e.sendResponseHeaders(200, r.length());
                e.getResponseBody().write(r.getBytes());
                e.getResponseBody().close();
            } catch (Exception ex) {}
        });
        s.start();

        String statusBNB = BNB_TP1 > 0 ? ("$" + BNB_TP1) : "Desligado (0)";
        System.out.println("CLOUD ON PORT " + port + " | EURO: " + EURO_AERO_MIN + "-" + EURO_AERO_MAX + " | BNB_TP1: " + statusBNB);
        try {
            sendTelegram("✅ NUVEM ON!\nPool Euro (4h): " + EURO_AERO_MIN + " - " + EURO_AERO_MAX + "\nAlvo BNB TP1: " + statusBNB);
        } catch (Exception e) {
            System.out.println("Erro Telegram inicial: " + e.getMessage());
        }

        while (true) {
            try {
                // 1. MONITORAMENTO POOL EURO (CONFIRMAÇÃO 4H)
                double precoAero = getPrecoPair(PAIR_AERODROME);
                System.out.println("EURO Aerodrome: $" + precoAero);

                if (precoAero < EURO_AERO_MIN || precoAero > EURO_AERO_MAX) {
                    String dirAtual = precoAero > EURO_AERO_MAX ? "ALTA" : "BAIXA";

                    if (!jaAlertouEuroAero) {
                        if (pendenteAeroInicio == 0) {
                            pendenteAeroInicio = System.currentTimeMillis();
                            pendenteAeroDir = dirAtual;
                            System.out.println("AERODROME suspeita de " + dirAtual + " - aguardando 4h");
                        } else if (!pendenteAeroDir.equals(dirAtual)) {
                            pendenteAeroInicio = System.currentTimeMillis();
                            pendenteAeroDir = dirAtual;
                        } else if (System.currentTimeMillis() - pendenteAeroInicio >= TEMPO_CONFIRMACAO) {
                            sendTelegram("🚨 EURO ROMPIMENTO DE " + dirAtual + " CONFIRMADO (4H)!\nEURC $" + String.format("%.5f", precoAero) + "\nSaiu do range [" + EURO_AERO_MIN + " - " + EURO_AERO_MAX + "] e segurou 4 horas fora.");
                            jaAlertouEuroAero = true;
                            pendenteAeroInicio = 0;
                        }
                    }
                } else {
                    if (pendenteAeroInicio != 0) {
                        System.out.println("AERODROME voltou para dentro do range - falso rompimento cancelado");
                    }
                    pendenteAeroInicio = 0;
                    pendenteAeroDir = "";
                    jaAlertouEuroAero = false;
                }

                // 2. MONITORAMENTO ALVO TP1 DA BNB (AVISO IMEDIATO NA HYPERLIQUID)
                if (BNB_TP1 > 0 && !jaAlertouBNB) {
                    double precoBNB = getPrecoHyperliquid("BNB");
                    System.out.println("BNB Hyperliquid: $" + precoBNB + " | Alvo TP1: $" + BNB_TP1);

                    if (precoBNB >= BNB_TP1) {
                        sendTelegram("🎯 BNB BATEU O TP1 ($" + String.format("%.2f", precoBNB) + " >= $" + BNB_TP1 + ")!\nEntre na Hyperliquid e suba o Stop Loss para o Breakeven (BE)!");
                        jaAlertouBNB = true;
                    }
                }

            } catch (Exception e) {
                System.out.println("Erro no loop: " + e.getMessage());
            }
            Thread.sleep(20000);
        }
    }

    static double getPrecoPair(String pairAddress) throws Exception {
        String baseDex = String.join("", "https://", "api.", "dexscreener", ".com", "/latest/dex/pairs/base/");
        String json = httpGet(baseDex + pairAddress);
        int i = json.indexOf("\"priceUsd\"");
        int j = json.indexOf(":", i) + 1;
        int k = json.indexOf(",", j);
        return Double.parseDouble(json.substring(j, k).replaceAll("[\"}]", "").trim());
    }

    static double getPrecoHyperliquid(String coin) throws Exception {
        String hlUrl = String.join("", "https://", "api.", "hyperliquid", ".xyz", "/info");
        URL url = new URL(hlUrl);
        HttpURLConnection c = (HttpURLConnection) url.openConnection();
        c.setRequestMethod("POST");
        c.setRequestProperty("Content-Type", "application/json");
        c.setDoOutput(true);
        String payload = "{\"type\":\"allMids\"}";
        try (OutputStream os = c.getOutputStream()) {
            os.write(payload.getBytes("UTF-8"));
        }
        BufferedReader br = new BufferedReader(new InputStreamReader(c.getInputStream()));
        StringBuilder sb = new StringBuilder();
        String l;
        while ((l = br.readLine()) != null) sb.append(l);
        String json = sb.toString();

        int i = json.indexOf("\"" + coin + "\"");
        int j = json.indexOf(":", i) + 1;
        int k = json.indexOf(",", j);
        if (k == -1) k = json.indexOf("}", j);
        return Double.parseDouble(json.substring(j, k).replaceAll("[\"}]", "").trim());
    }

    static String httpGet(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestProperty("User-Agent", "Mozilla/5.0");
        BufferedReader br = new BufferedReader(new InputStreamReader(c.getInputStream()));
        StringBuilder sb = new StringBuilder();
        String l;
        while ((l = br.readLine()) != null) sb.append(l);
        return sb.toString();
    }

    static void sendTelegram(String msg) throws Exception {
        String tgBase = String.join("", "https://", "api.", "telegram", ".org", "/bot");
        String url = tgBase + BOT_TOKEN + "/sendMessage?chat_id=" + CHAT_ID + "&text=" + URLEncoder.encode(msg, "UTF-8");
        httpGet(url);
    }
}
