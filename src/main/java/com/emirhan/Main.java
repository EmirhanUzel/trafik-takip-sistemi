package com.emirhan;

import org.eclipse.paho.client.mqttv3.*;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.json.JSONObject;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.PutItemRequest;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.TrustManagerFactory;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.Socket;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.time.Instant;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

public class Main {

    private static final String ENDPOINT       = "YOUR_ENDPOINT-ats.iot.us-east-1.amazonaws.com";
    private static final int    MQTT_PORT      = 8883;
    private static final int    ALPN_PORT      = 443;
    private static final String CLIENT_ID      = "trafik-sensoru";
    private static final String TOPIC          = "trafik/veri";
    private static final String DYNAMODB_TABLE = "trafik-verileri";
    private static final int    INTERVAL       = 5000; // ms
    private static final int    CONNECT_TIMEOUT_SECONDS = 15;

    private static final List<String> KAVSAK_LISTESI = List.of(
            "Ziyapaşa - Atatürk Cad.",
            "Seyhan - Turhan Cemal Beriker Blv.",
            "Çukurova - Mimar Sinan Cad.",
            "Yüreğir - Adalet Cad.",
            "Sarıçam - İsmet İnönü Blv."
    );

    public static void main(String[] args) throws Exception {
        System.out.println("Trafik IoT veri ureticisi baslatiliyor...");
        System.out.println("AWS IoT endpoint: " + ENDPOINT);
        System.out.println("MQTT portlari: " + MQTT_PORT + " ve " + ALPN_PORT);
        System.out.println("MQTT topic: " + TOPIC);
        System.out.println("DynamoDB tablo: " + DYNAMODB_TABLE);
        System.out.println("Timestamp alani aktif: DynamoDB kayitlari gercek zamana gore siralanacak.");

        try {
            run();
        } catch (Exception e) {
            System.err.println("Uygulama baslatilamadi: " + e.getMessage());
            System.err.println("Kontrol et: AWS sertifikalari, internet baglantisi, IoT policy, DynamoDB tablo adi ve AWS credentials.");
            e.printStackTrace();
            throw e;
        }
    }

    private static void run() throws Exception {
        System.out.println("TLS sertifikalari yukleniyor...");
        SSLContext sslContext = buildSslContext();
        System.out.println("TLS sertifikalari hazir.");

        MqttClient client = connectToAwsIot(sslContext);
        System.out.println("AWS IoT Core'a baglanildi.");

        System.out.println("DynamoDB istemcisi hazirlaniyor...");
        DynamoDbClient dynamoDb = DynamoDbClient.builder()
                .region(Region.US_EAST_1)
                .credentialsProvider(DefaultCredentialsProvider.create())
                .build();
        System.out.println("DynamoDB istemcisi hazir.");

        Random random = new Random();
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("HH:mm:ss");

        while (true) {
            String kavsak   = KAVSAK_LISTESI.get(random.nextInt(KAVSAK_LISTESI.size()));
            int aracSayisi  = 50 + random.nextInt(251); // 50–300
            String yogunluk = yogunlukHesapla(aracSayisi);
            String saat     = LocalTime.now().format(formatter);
            String timestamp = Instant.now().toString();

            JSONObject payload = new JSONObject();
            payload.put("kavşak",      kavsak);
            payload.put("araç_sayısı", aracSayisi);
            payload.put("yoğunluk",    yogunluk);
            payload.put("saat",        saat);
            payload.put("timestamp",   timestamp);

            String json = payload.toString();

            // MQTT'ye gönder
            MqttMessage message = new MqttMessage(json.getBytes());
            message.setQos(1);
            client.publish(TOPIC, message);

            // DynamoDB'ye kaydet
            dynamoDb.putItem(PutItemRequest.builder()
                    .tableName(DYNAMODB_TABLE)
                    .item(Map.of(
                            "id",          AttributeValue.fromS(UUID.randomUUID().toString()),
                            "kavşak",      AttributeValue.fromS(kavsak),
                            "araç_sayısı", AttributeValue.fromN(String.valueOf(aracSayisi)),
                            "yoğunluk",    AttributeValue.fromS(yogunluk),
                            "saat",        AttributeValue.fromS(saat),
                            "timestamp",   AttributeValue.fromS(timestamp)
                    ))
                    .build());

            System.out.println("MQTT + DynamoDB -> " + json);
            Thread.sleep(INTERVAL);
        }
    }

    private static MqttClient connectToAwsIot(SSLContext sslContext) throws MqttException {
        try {
            return connectWithPort(sslContext.getSocketFactory(), MQTT_PORT, false);
        } catch (MqttException firstError) {
            System.err.println("Port " + MQTT_PORT + " ile baglanti kurulamadi: " + firstError.getMessage());
            System.err.println("Port " + ALPN_PORT + " uzerinden ALPN ile tekrar deneniyor...");
            try {
                return connectWithPort(new AlpnSocketFactory(sslContext.getSocketFactory()), ALPN_PORT, true);
            } catch (MqttException secondError) {
                secondError.addSuppressed(firstError);
                throw secondError;
            }
        }
    }

    private static MqttClient connectWithPort(SSLSocketFactory socketFactory, int port, boolean alpn)
            throws MqttException {
        String broker = "ssl://" + ENDPOINT + ":" + port;

        MqttConnectOptions options = new MqttConnectOptions();
        options.setSocketFactory(socketFactory);
        options.setCleanSession(true);
        options.setConnectionTimeout(CONNECT_TIMEOUT_SECONDS);
        options.setKeepAliveInterval(30);

        MqttClient client = new MqttClient(broker, CLIENT_ID + "-" + port, new MemoryPersistence());
        System.out.println("AWS IoT Core'a baglaniliyor: " + broker + (alpn ? " (ALPN)" : ""));
        client.connect(options);
        return client;
    }

    // Wraps a PKCS#1 RSAPrivateKey DER into a PKCS#8 PrivateKeyInfo DER so Java's
    // RSA KeyFactory can parse it without Bouncy Castle.
    private static byte[] pkcs1ToPkcs8(byte[] pkcs1) {
        int keyLen     = pkcs1.length;
        int contentLen = 22 + keyLen; // version(3) + algId(15) + octetStringHeader(4) + key
        byte[] out = new byte[4 + contentLen];
        int p = 0;
        out[p++] = 0x30; out[p++] = (byte) 0x82;               // SEQUENCE (outer)
        out[p++] = (byte) ((contentLen >> 8) & 0xff);
        out[p++] = (byte) (contentLen & 0xff);
        out[p++] = 0x02; out[p++] = 0x01; out[p++] = 0x00;    // INTEGER version=0
        out[p++] = 0x30; out[p++] = 0x0d;                      // SEQUENCE algId
        out[p++] = 0x06; out[p++] = 0x09;                      // OID rsaEncryption
        out[p++] = 0x2a; out[p++] = (byte) 0x86; out[p++] = 0x48;
        out[p++] = (byte) 0x86; out[p++] = (byte) 0xf7; out[p++] = 0x0d;
        out[p++] = 0x01; out[p++] = 0x01; out[p++] = 0x01;
        out[p++] = 0x05; out[p++] = 0x00;                      // NULL
        out[p++] = 0x04; out[p++] = (byte) 0x82;               // OCTET STRING
        out[p++] = (byte) ((keyLen >> 8) & 0xff);
        out[p++] = (byte) (keyLen & 0xff);
        System.arraycopy(pkcs1, 0, out, p, keyLen);
        return out;
    }

    private static String yogunlukHesapla(int aracSayisi) {
        if (aracSayisi < 100) return "DÜŞÜK";
        if (aracSayisi < 200) return "ORTA";
        return "YÜKSEK";
    }

    private static SSLContext buildSslContext() throws Exception {
        // Root CA
        CertificateFactory cf = CertificateFactory.getInstance("X.509");

        Certificate caCert;
        try (InputStream is = Main.class.getResourceAsStream("/AmazonRootCA1.pem")) {
            if (is == null) throw new IllegalStateException("AmazonRootCA1.pem bulunamadi.");
            caCert = cf.generateCertificate(is);
        }

        KeyStore caKeyStore = KeyStore.getInstance(KeyStore.getDefaultType());
        caKeyStore.load(null, null);
        caKeyStore.setCertificateEntry("ca", caCert);

        TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tmf.init(caKeyStore);

        // Client certificate
        Certificate clientCert;
        try (InputStream is = Main.class.getResourceAsStream("/certificate.pem.crt")) {
            if (is == null) throw new IllegalStateException("certificate.pem.crt bulunamadi.");
            clientCert = cf.generateCertificate(is);
        }

        // Private key — supports both PKCS#1 (BEGIN RSA PRIVATE KEY) and PKCS#8 (BEGIN PRIVATE KEY)
        PrivateKey privateKey;
        try (InputStream is = Main.class.getResourceAsStream("/private.pem.key")) {
            if (is == null) throw new IllegalStateException("private.pem.key bulunamadi.");
            String pem = new String(is.readAllBytes());
            String stripped = pem
                    .replaceAll("-----BEGIN.*?-----", "")
                    .replaceAll("-----END.*?-----", "")
                    .replaceAll("\\s+", "");
            byte[] der = Base64.getDecoder().decode(stripped);
            byte[] pkcs8 = pem.contains("BEGIN RSA PRIVATE KEY") ? pkcs1ToPkcs8(der) : der;
            privateKey = KeyFactory.getInstance("RSA")
                    .generatePrivate(new PKCS8EncodedKeySpec(pkcs8));
        }

        KeyStore clientKeyStore = KeyStore.getInstance(KeyStore.getDefaultType());
        clientKeyStore.load(null, null);
        char[] emptyPass = new char[0];
        clientKeyStore.setCertificateEntry("client", clientCert);
        clientKeyStore.setKeyEntry("private", privateKey, emptyPass, new Certificate[]{clientCert});

        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(clientKeyStore, emptyPass);

        SSLContext sslContext = SSLContext.getInstance("TLS");
        sslContext.init(kmf.getKeyManagers(), tmf.getTrustManagers(), null);
        return sslContext;
    }

    private static final class AlpnSocketFactory extends SSLSocketFactory {
        private final SSLSocketFactory delegate;

        private AlpnSocketFactory(SSLSocketFactory delegate) {
            this.delegate = delegate;
        }

        @Override
        public String[] getDefaultCipherSuites() {
            return delegate.getDefaultCipherSuites();
        }

        @Override
        public String[] getSupportedCipherSuites() {
            return delegate.getSupportedCipherSuites();
        }

        @Override
        public Socket createSocket(Socket socket, String host, int port, boolean autoClose) throws IOException {
            return withAlpn(delegate.createSocket(socket, host, port, autoClose));
        }

        @Override
        public Socket createSocket(String host, int port) throws IOException {
            return withAlpn(delegate.createSocket(host, port));
        }

        @Override
        public Socket createSocket(String host, int port, InetAddress localHost, int localPort) throws IOException {
            return withAlpn(delegate.createSocket(host, port, localHost, localPort));
        }

        @Override
        public Socket createSocket(InetAddress host, int port) throws IOException {
            return withAlpn(delegate.createSocket(host, port));
        }

        @Override
        public Socket createSocket(InetAddress address, int port, InetAddress localAddress, int localPort)
                throws IOException {
            return withAlpn(delegate.createSocket(address, port, localAddress, localPort));
        }

        private Socket withAlpn(Socket socket) {
            if (socket instanceof SSLSocket sslSocket) {
                SSLParameters parameters = sslSocket.getSSLParameters();
                parameters.setApplicationProtocols(new String[]{"x-amzn-mqtt-ca"});
                sslSocket.setSSLParameters(parameters);
            }
            return socket;
        }
    }
}
