package local.notificationmanager;

import android.app.NotificationChannel;
import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.List;

public final class ChannelService extends Binder {
    static final String DESCRIPTOR = "local.notificationmanager.ChannelService";
    static final int LIST = FIRST_CALL_TRANSACTION;
    static final int UPDATE = FIRST_CALL_TRANSACTION + 1;
    private static final int DESTROY = 16777115;

    @Override
    protected boolean onTransact(int code, Parcel data, Parcel reply, int flags)
            throws RemoteException {
        if (code == DESTROY) {
            System.exit(0);
            return true;
        }
        if (code != LIST && code != UPDATE) return super.onTransact(code, data, reply, flags);
        data.enforceInterface(DESCRIPTOR);
        String pkg = data.readString();
        int uid = data.readInt();
        long identity = Binder.clearCallingIdentity();
        try {
            IBinder binder = (IBinder) Class.forName("android.os.ServiceManager")
                    .getMethod("getService", String.class).invoke(null, "notification");
            Class<?> api = Class.forName("android.app.INotificationManager");
            Object manager = Class.forName(api.getName() + "$Stub")
                    .getMethod("asInterface", IBinder.class).invoke(null, binder);
            if (code == LIST) {
                Method read = api.getMethod("getNotificationChannelsForPackage",
                        String.class, int.class, boolean.class);
                Object slice = read.invoke(manager, pkg, uid, false);
                @SuppressWarnings("unchecked")
                List<NotificationChannel> channels = (List<NotificationChannel>)
                        slice.getClass().getMethod("getList").invoke(slice);
                reply.writeNoException();
                reply.writeTypedList(channels);
            } else {
                NotificationChannel channel = NotificationChannel.CREATOR.createFromParcel(data);
                api.getMethod("updateNotificationChannelForPackage",
                        String.class, int.class, NotificationChannel.class)
                        .invoke(manager, pkg, uid, channel);
                reply.writeNoException();
            }
            return true;
        } catch (ReflectiveOperationException error) {
            Throwable cause = error instanceof InvocationTargetException ? error.getCause() : error;
            throw new IllegalStateException(cause.toString());
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }
}
