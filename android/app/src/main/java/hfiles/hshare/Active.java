package hfiles.hshare;
import android.app.*;
import android.content.*;
import android.os.IBinder;

public final class Active extends Service {
    public IBinder onBind(Intent i) {
        return null;
    }
    public void onCreate() {
        super.onCreate();
        getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel("hshare","H Share",NotificationManager.IMPORTANCE_LOW));
        startForeground(53317,new Notification.Builder(this,"hshare").setContentTitle("H Share")
        .setContentText("Sharing on your local network").setSmallIcon(android.R.drawable.stat_sys_upload)
        .setOngoing(true).build());
    }
    public int onStartCommand(Intent i,int f,int id) {
        return START_NOT_STICKY;
    }
    public void onTimeout(int start,int type) {
        stopSelf();
    }
}
