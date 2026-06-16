# Trafik IoT Takip Sistemi

AWS IoT Core, MQTT ve DynamoDB kullanarak gerçek zamanlı trafik yoğunluğu verisi üreten ve izleyen Java tabanlı IoT projesi.

## Mimari

```
[Java MQTT Publisher] → [AWS IoT Core] → [DynamoDB]
                                              ↑
                                    [Java HTTP API + Dashboard]
```

## Özellikler

- Her 5 saniyede bir rastgele kavşak verisi üretir (araç sayısı, yoğunluk)
- MQTT üzerinden AWS IoT Core'a TLS ile bağlanır (port 8883, ALPN fallback 443)
- Verileri DynamoDB tablosuna kaydeder
- Dahili HTTP sunucusu üzerinden canlı dashboard sunar (`http://localhost:8080`)

## Proje Yapısı

```
src/main/java/com/emirhan/
├── Main.java          # MQTT yayıncı + DynamoDB yazıcı
└── ApiServer.java     # HTTP API ve dashboard sunucusu

src/main/resources/
├── AmazonRootCA1.pem     # Amazon Root CA (örnek - kendi sertifikanızı ekleyin)
├── certificate.pem.crt   # Cihaz sertifikası (örnek - kendi sertifikanızı ekleyin)
└── private.pem.key       # Private key (örnek - kendi anahtarınızı ekleyin)

dashboard.html             # Gerçek zamanlı web arayüzü
pom.xml                    # Maven bağımlılıkları
```

## Kurulum

### Gereksinimler

- Java 21+
- Maven 3.8+
- AWS hesabı (IoT Core + DynamoDB erişimi)

### 1. AWS IoT Core Ayarları

1. AWS IoT Console'da bir **Thing** oluşturun
2. Sertifikaları indirin ve `src/main/resources/` klasörüne koyun:
   - `certificate.pem.crt`
   - `private.pem.key`
   - `AmazonRootCA1.pem` → [buradan indirin](https://www.amazontrust.com/repository/AmazonRootCA1.pem)
3. IoT Policy oluşturup sertifikaya bağlayın (`iot:Connect`, `iot:Publish` izinleri gerekli)

### 2. DynamoDB Tablosu

```
Tablo adı : trafik-verileri
Partition key: id (String)
```

### 3. Endpoint Ayarı

`Main.java` içindeki `ENDPOINT` sabitini kendi AWS IoT endpoint'inizle değiştirin:

```java
private static final String ENDPOINT = "xxxxxxxxxxxxxxx-ats.iot.us-east-1.amazonaws.com";
```

AWS IoT Console → Settings → Device data endpoint bölümünden bulabilirsiniz.

### 4. AWS Kimlik Bilgileri

AWS CLI ile kimlik doğrulaması yapın:

```bash
aws configure
```

veya environment variable olarak:

```bash
set AWS_ACCESS_KEY_ID=...
set AWS_SECRET_ACCESS_KEY=...
set AWS_DEFAULT_REGION=us-east-1
```

## Çalıştırma

### MQTT Yayıncısını Başlat

```bash
mvn exec:java
```

### Dashboard Sunucusunu Başlat

```bash
mvn exec:java -Papi
```

Tarayıcıda açın: `http://localhost:8080`

## Dashboard

Gerçek zamanlı trafik yoğunluğu tablosu ve istatistikler:

- Düşük yoğunluk: < 100 araç
- Orta yoğunluk: 100–199 araç  
- Yüksek yoğunluk: ≥ 200 araç

## Teknolojiler

| Bileşen | Teknoloji |
|---------|-----------|
| Dil | Java 21 |
| Build | Maven |
| IoT Protokolü | MQTT (Eclipse Paho) |
| Bulut | AWS IoT Core |
| Veritabanı | AWS DynamoDB v2 SDK |
| TLS | PKCS#1 / PKCS#8 RSA + ALPN |
| Dashboard | Vanilla HTML/CSS/JS |