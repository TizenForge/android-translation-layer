package android.app;

import android.atl.AtlLoadedApp;
import android.atl.AtlLoadedAppManager;
import android.atl.annotation.Export;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageParser;
import android.os.Bundle;
import android.os.Environment;
import android.security.net.config.ApplicationConfig;
import android.security.net.config.ManifestConfigSource;
import com.android.internal.os.RuntimeInit;
import dalvik.system.BaseDexClassLoader;
import dalvik.system.DexFile;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;

// The instrumentation part of ActivityThread.handleBindApplication. The backend calls it between the providers and Application.onCreate.
final class InstrumentationLauncher {
	private InstrumentationLauncher() {}

	@Export
	private static void launch(String className, Intent arguments) {
		RuntimeInit.setInstrumented();
		try {
			AtlLoadedApp app = AtlLoadedApp.getPrimaryApplication();
			AtlLoadedApp test = app;
			int slash = className.indexOf('/');
			if (slash >= 0) {
				File apk = installedApk(className.substring(0, slash));
				className = className.substring(slash + 1);
				addToClassPath(app.class_loader, apk, true);
				test = AtlLoadedApp.loadInstrumentation(apk.getPath(), app.class_loader);
				AtlLoadedAppManager.setInstrumentation(test);
			}
			String targetPackage = targetPackage(test, className);
			if (targetPackage != null && !targetPackage.equals(app.pkg.packageName)) {
				File apk = installedApk(targetPackage);
				app.addSplitResources(apk.getPath());
				addToClassPath(app.class_loader, apk, false);
				// The process of an instrumentation has the network policy of the target package.
				AtlLoadedApp target = AtlLoadedApp.loadForeign(apk.getPath());
				int cleartext = ApplicationInfo.FLAG_USES_CLEARTEXT_TRAFFIC;
				app.pkg.applicationInfo.flags = app.pkg.applicationInfo.flags & ~cleartext | target.pkg.applicationInfo.flags & cleartext;
				ApplicationConfig.setDefaultInstance(new ApplicationConfig(new ManifestConfigSource(target.createContext(0))));
			}
			Instrumentation instrumentation = app.loadClass(className).asSubclass(Instrumentation.class).getConstructor().newInstance();
			ActivityThread thread = ActivityThread.currentActivityThread();
			Context instrContext = test.createContext(0);
			Context appContext = app.createContext(0);
			instrumentation.init(thread, instrContext, appContext, new ComponentName(test.pkg.packageName, className));
			thread.mInstrumentation = instrumentation;
			Bundle extras = arguments != null ? arguments.getExtras() : null;
			instrumentation.onCreate(extras != null ? extras : new Bundle());
		} catch (Exception e) {
			Thread.getDefaultUncaughtExceptionHandler().uncaughtException(Thread.currentThread(), e);
		}
	}

	private static File installedApk(String packageName) {
		return new File(Environment.getExternalStorageDirectory(), "../_installed_apks_/" + packageName + ".apk");
	}

	private static String targetPackage(AtlLoadedApp app, String className) {
		for (PackageParser.Instrumentation instrumentation : app.pkg.instrumentation)
			if (className.equals(instrumentation.className))
				return instrumentation.info.targetPackage;
		return null;
	}

	private static void addToClassPath(ClassLoader loader, File apk, boolean first) throws IOException, ReflectiveOperationException {
		Field pathListField = BaseDexClassLoader.class.getDeclaredField("pathList");
		pathListField.setAccessible(true);
		Object pathList = pathListField.get(loader);
		Field elementsField = pathList.getClass().getDeclaredField("dexElements");
		elementsField.setAccessible(true);
		Object[] elements = (Object[])elementsField.get(pathList);
		Class<?> elementClass = elements.getClass().getComponentType();
		Constructor<?> constructor = elementClass.getDeclaredConstructor(DexFile.class, File.class);
		constructor.setAccessible(true);
		Object[] all = (Object[])Array.newInstance(elementClass, elements.length + 1);
		System.arraycopy(elements, 0, all, first ? 1 : 0, elements.length);
		all[first ? 0 : elements.length] = constructor.newInstance(DexFile.loadDex(apk.getCanonicalPath(), null, 0), apk);
		elementsField.set(pathList, all);
	}
}
