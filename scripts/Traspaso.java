import com.android.apksig.SigningCertificateLineage;
import java.io.*; import java.security.*; import java.security.cert.*;
/**
 * Deja que un certificado nuevo continúe la firma de la clave de depuración con la que se entregó hasta la 0.4.4.
 * Solo necesita la clave vieja y el certificado público nuevo: la clave privada nueva no sale de su dueño.
 *
 *   java -cp $ANDROID_HOME/build-tools/36.0.0/lib/apksigner.jar scripts/Traspaso.java VIEJA.keystore NUEVO.cer firma/traductor.lineage
 */
class Traspaso {
  public static void main(String[] a) throws Exception {
    KeyStore ks = KeyStore.getInstance(new File(a[0]), "android".toCharArray());
    PrivateKey old = (PrivateKey) ks.getKey("androiddebugkey", "android".toCharArray());
    X509Certificate oldCert = (X509Certificate) ks.getCertificate("androiddebugkey"), next;
    try (InputStream in = new FileInputStream(a[1])) { next = (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(in); }
    var parent = new SigningCertificateLineage.SignerConfig.Builder(old, oldCert).build();
    // La clave privada nueva no interviene en el traspaso: se pone la vieja para cumplir con la firma del método.
    var child = new SigningCertificateLineage.SignerConfig.Builder(old, next).build();
    new SigningCertificateLineage.Builder(parent, child).build().writeToFile(new File(a[2]));
  }
}
