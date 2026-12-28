package hfiles.hshare;
import java.util.Locale;

/** Public discovery ID only. This visual pattern is not an authentication check. */
final class AvatarStyle {
 final int hue,accent,fur,accessory,phase,tempo,mark,animal;
 final int[] rim=new int[16];
 AvatarStyle(String id){
   String key=id.toUpperCase(Locale.ROOT);
   if(!key.matches("[0-9A-F]{64}"))throw new IllegalArgumentException("Expected discovery ID");
   int[] bits=new int[32];
   for(int i=0;i<32;i++)bits[i]=Integer.parseInt(key.substring(i*2,i*2+2),16);
   hue=bits[0]*360/256;accent=(hue+35+bits[1]%95)%360;
   fur=(hue+120+bits[2]%120)%360;
   accessory=bits[3]%4;phase=(bits[4]*256+bits[5])%4200;
   tempo=3500+bits[6]*6;mark=bits[7]%4;animal=bits[8]%5;
   for(int i=0;i<16;i++)rim[i]=(bits[i]^bits[i+16])&3;
 }
}
