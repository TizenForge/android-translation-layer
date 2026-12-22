package android.webkit;

import java.lang.reflect.Array;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

final class JavaBridge {
	static final String PROMPT_PREFIX = "\u0001atl-java-bridge\u0001";

	private static final String ERROR_UNKNOWN_OBJECT_ID = "Unknown Java object ID";
	private static final String ERROR_OBJECT_IS_GONE = "Java object is gone";
	private static final String ERROR_METHOD_NOT_FOUND = "Method not found";
	private static final String ERROR_GET_CLASS_BLOCKED = "Access to java.lang.Object.getClass is blocked";
	private static final String ERROR_JAVA_EXCEPTION = "Java exception was raised during method invocation";
	private static final String ERROR_NON_ASSIGNABLE = "The type of the object passed to the method is incompatible with the type of method's argument";

	// The page side of the bridge: the value conversion of GinJavaBridgeValueConverter and the checks of GinJavaFunctionInvocationHelper.
	private static final String SHIM_START = "(function(){'use strict';if(window.__atlJavaBridge)return;var P=";
	private static final String SHIM_END = ",prompt=window.prompt,stringify=JSON.stringify,parse=JSON.parse,ids=new WeakMap(),cache={},NONE={}," +
		"tagOf=Object.prototype.toString,keys=Object.keys,isArray=Array.isArray,isView=ArrayBuffer.isView;" +
		"function num(x,integer){if(x!==x||x===1/0||x===-1/0)return {$:'f',v:String(x)};if(x===0&&1/x<0)return {$:'d',v:'-0'};return integer&&(x|0)===x?x:{$:'d',v:x};}" +
		"function enc(x,path){if(path.length>=100)return NONE;if(x===undefined)return {$:'u'};if(x===null)return null;var t=typeof x;" +
		"if(t==='boolean'||t==='string')return x;if(t==='number')return num(x,true);if(t!=='object'&&t!=='function')return NONE;" +
		"var id=ids.get(x);if(id!==undefined)return {$:'o',v:id};if(path.indexOf(x)>=0)return NONE;" +
		"var tag=tagOf.call(x).slice(8,-1),r=[],i,v;" +
		"if(isView(x)||tag==='ArrayBuffer'||tag==='SharedArrayBuffer'){" +
		"if(!isView(x)||tag==='DataView'||tag==='BigInt64Array'||tag==='BigUint64Array')return {$:'u'};" +
		"for(i=0;i<x.length;i++)r.push(tag==='Uint32Array'?{$:'i',v:x[i]}:tag==='Float32Array'||tag==='Float64Array'?num(x[i],false):x[i]);return {$:'a',v:r};}" +
		"path.push(x);if(isArray(x)){for(i=0;i<x.length;i++){v=i in x?enc(x[i],path):NONE;r.push(v===NONE?null:v);}r={$:'a',v:r};}" +
		"else{var k=keys(x),m={};for(i=0;i<k.length;i++){v=enc(x[k[i]],path);if(v!==NONE)m[k[i]]=v;}r={$:'m',v:m};}path.pop();return r;}" +
		"function dec(v){if(v!==null&&typeof v==='object'){if(v.$==='u')return undefined;if(v.$==='f')return Number(v.v);if(v.$==='o')return wrap(v.id,v.m);}return v;}" +
		"function method(name){return ({m(){" +
		"var id=ids.get(this);if(id===undefined)throw new Error(\"Java bridge method can't be invoked on a non-injected object\");" +
		"var a=[],i,v;for(i=0;i<arguments.length;i++){v=enc(arguments[i],[]);a.push(v===NONE?null:v);}" +
		"var r=prompt.call(window,P+stringify([id,name,a]),'');if(!r)throw new Error('Java bridge method invocation error');" +
		"r=parse(r);if('e' in r)throw new Error(r.e);return dec(r.v);}}).m;}" +
		"function wrap(id,methods){var o=cache[id];if(o)return o;o={};ids.set(o,id);cache[id]=o;" +
		"for(var i=0;i<methods.length;i++)o[methods[i]]=method(methods[i]);return o;}" +
		"Object.defineProperty(window,'__atlJavaBridge',{value:wrap});})();";

	private static final Object UNDEFINED = new Object();

	private static final class ObjectId {
		final int id;
		ObjectId(int id) { this.id = id; }
	}

	private static final class NonFinite {
		final float value;
		NonFinite(float value) { this.value = value; }
	}

	private static final class CoercionError extends Exception {}

	private final Class<? extends java.lang.annotation.Annotation> safeAnnotation;
	private final Map<String, Integer> named = new LinkedHashMap<String, Integer>();
	private final Map<Integer, Object> objects = new HashMap<Integer, Object>();
	private final IdentityHashMap<Object, Integer> ids = new IdentityHashMap<Object, Integer>();
	private int nextId = 1;

	JavaBridge(Class<? extends java.lang.annotation.Annotation> safeAnnotation) {
		this.safeAnnotation = safeAnnotation;
	}

	synchronized void addNamedObject(Object object, String name) {
		named.put(name, idOf(object));
	}

	synchronized void removeNamedObject(String name) {
		named.remove(name);
	}

	synchronized void documentAvailable() {
		Iterator<Map.Entry<Integer, Object>> it = objects.entrySet().iterator();
		while (it.hasNext()) {
			Map.Entry<Integer, Object> entry = it.next();
			if (!named.containsValue(entry.getKey())) {
				ids.remove(entry.getValue());
				it.remove();
			}
		}
	}

	synchronized String script() {
		StringBuilder script = new StringBuilder(SHIM_START).append(JSONObject.quote(PROMPT_PREFIX)).append(SHIM_END);
		for (Map.Entry<String, Integer> entry : named.entrySet()) {
			script.append("window[").append(JSONObject.quote(entry.getKey())).append("]=__atlJavaBridge(")
			    .append(entry.getValue()).append(',').append(methodNames(objects.get(entry.getValue())).toString()).append(");");
		}
		return script.toString();
	}

	private int idOf(Object object) {
		Integer id = ids.get(object);
		if (id == null) {
			id = nextId++;
			ids.put(object, id);
			objects.put(id, object);
		}
		return id;
	}

	private synchronized Object objectOf(int id) {
		return objects.get(id);
	}

	private List<Method> methods(Object object) {
		List<Method> result = new ArrayList<Method>();
		for (Method method : object.getClass().getMethods()) {
			if (safeAnnotation == null || method.isAnnotationPresent(safeAnnotation))
				result.add(method);
		}
		return result;
	}

	private JSONArray methodNames(Object object) {
		JSONArray names = new JSONArray();
		List<String> seen = new ArrayList<String>();
		for (Method method : methods(object)) {
			if (!seen.contains(method.getName())) {
				seen.add(method.getName());
				names.put(method.getName());
			}
		}
		return names;
	}

	String invoke(String message) {
		JSONObject reply = new JSONObject();
		try {
			try {
				JSONArray call = new JSONArray(message);
				Object object = objectOf(call.getInt(0));
				if (object == null) {
					reply.put("e", ERROR_UNKNOWN_OBJECT_ID);
					return reply.toString();
				}
				String name = call.getString(1);
				JSONArray encoded = call.getJSONArray(2);
				Method method = null;
				for (Method m : methods(object)) {
					if (m.getName().equals(name) && m.getParameterTypes().length == encoded.length()) {
						method = m;
						break;
					}
				}
				if (method == null) {
					reply.put("e", ERROR_METHOD_NOT_FOUND);
					return reply.toString();
				}
				if (safeAnnotation == null && method.getName().equals("getClass") && method.getParameterTypes().length == 0) {
					reply.put("e", ERROR_GET_CLASS_BLOCKED);
					return reply.toString();
				}
				Class<?>[] types = method.getParameterTypes();
				Object[] parameters = new Object[types.length];
				boolean nonAssignable = false;
				for (int i = 0; i < types.length; i++) {
					try {
						parameters[i] = coerce(decode(encoded.get(i)), types[i], true);
					} catch (CoercionError e) {
						nonAssignable = true;
					}
				}
				if (nonAssignable) {
					reply.put("e", ERROR_NON_ASSIGNABLE);
					return reply.toString();
				}
				reply.put("v", invokeMethod(object, method, parameters));
			} catch (InvocationTargetException | IllegalAccessException e) {
				reply = new JSONObject();
				reply.put("e", ERROR_JAVA_EXCEPTION);
			}
		} catch (JSONException e) {
			return null;
		}
		return reply.toString();
	}

	private Object invokeMethod(Object object, Method method, Object[] parameters) throws InvocationTargetException, IllegalAccessException, JSONException {
		Class<?> type = method.getReturnType();
		// The Chromium bridge does not call a method that returns an array.
		if (type.isArray())
			return tagged("u");
		method.setAccessible(true);
		Object result = method.invoke(object, parameters);
		if (type == void.class)
			return tagged("u");
		if (type == boolean.class)
			return result;
		if (type == byte.class || type == short.class || type == int.class)
			return ((Number)result).intValue();
		if (type == char.class)
			return (int)(Character)result;
		if (type == long.class)
			return (double)(Long)result;
		if (type == float.class || type == double.class) {
			double value = type == float.class ? (double)(Float)result : (Double)result;
			if (Double.isNaN(value) || Double.isInfinite(value))
				return tagged("f").put("v", Double.toString(value));
			return value;
		}
		if (type == String.class)
			return result == null ? tagged("u") : result;
		if (result == null)
			return JSONObject.NULL;
		int id;
		synchronized (this) {
			id = idOf(result);
		}
		return tagged("o").put("id", id).put("m", methodNames(result));
	}

	private static JSONObject tagged(String tag) throws JSONException {
		return new JSONObject().put("$", tag);
	}

	private Object decode(Object json) throws JSONException {
		if (json == JSONObject.NULL)
			return null;
		if (json instanceof Integer || json instanceof Long)
			return ((Number)json).longValue();
		if (json instanceof Double)
			return json;
		if (json instanceof JSONObject) {
			JSONObject object = (JSONObject)json;
			String tag = object.getString("$");
			switch (tag) {
				case "u":
					return UNDEFINED;
				case "d":
					return object.getDouble("v");
				case "i":
					return object.getLong("v");
				case "f":
					return new NonFinite(Float.parseFloat(object.getString("v")));
				case "o":
					return new ObjectId(object.getInt("v"));
				case "a": {
					JSONArray array = object.getJSONArray("v");
					List<Object> list = new ArrayList<Object>();
					for (int i = 0; i < array.length(); i++)
						list.add(decode(array.get(i)));
					return list;
				}
				case "m": {
					JSONObject members = object.getJSONObject("v");
					Map<String, Object> map = new HashMap<String, Object>();
					Iterator<String> keys = members.keys();
					while (keys.hasNext()) {
						String key = keys.next();
						map.put(key, decode(members.get(key)));
					}
					return map;
				}
			}
			return null;
		}
		return json;
	}

	private static boolean isObjectType(Class<?> type) {
		return !type.isPrimitive() && !type.isArray() && type != String.class;
	}

	private static Object zero(Class<?> type) {
		if (type == byte.class)
			return (byte)0;
		if (type == char.class)
			return (char)0;
		if (type == short.class)
			return (short)0;
		if (type == int.class)
			return 0;
		if (type == long.class)
			return 0L;
		if (type == float.class)
			return 0f;
		if (type == double.class)
			return 0d;
		if (type == boolean.class)
			return false;
		return null;
	}

	private Object coerce(Object value, Class<?> type, boolean coerceToString) throws CoercionError {
		if (value instanceof Long)
			return coerceInteger((Long)value, type, coerceToString);
		if (value instanceof Double)
			return coerceDouble((Double)value, type, coerceToString);
		if (value instanceof NonFinite)
			return coerceDouble(((NonFinite)value).value, type, coerceToString);
		if (value instanceof Boolean)
			return coerceBoolean((Boolean)value, type, coerceToString);
		if (value instanceof String)
			return coerceString((String)value, type);
		if (value instanceof List || value instanceof Map || value instanceof ObjectId)
			return coerceObject(value, type, coerceToString);
		return coerceNullOrUndefined(value == UNDEFINED, type, coerceToString);
	}

	private static Object coerceInteger(long value, Class<?> type, boolean coerceToString) {
		if (type == byte.class)
			return (byte)value;
		if (type == char.class)
			return (char)value;
		if (type == short.class)
			return (short)value;
		if (type == int.class)
			return (int)value;
		if (type == long.class)
			return value;
		if (type == float.class)
			return (float)value;
		if (type == double.class)
			return (double)value;
		if (type == String.class)
			return coerceToString ? Long.toString(value) : null;
		if (type == boolean.class)
			return false;
		return null;
	}

	private static double roundTowardsZero(double x) {
		if (Double.isNaN(x))
			return 0.0;
		return x > 0.0 ? Math.floor(x) : Math.ceil(x);
	}

	private static int roundToInt(double x) {
		double intermediate = roundTowardsZero(x);
		intermediate = Math.min(intermediate, Integer.MAX_VALUE);
		intermediate = Math.max(intermediate, Integer.MIN_VALUE);
		return (int)intermediate;
	}

	private static long roundToLong(double x) {
		double intermediate = roundTowardsZero(x);
		final long limit = Long.MAX_VALUE - (1L << 10) + 1;
		if (intermediate > (double)limit)
			return Long.MAX_VALUE;
		if (intermediate < (double)-limit)
			return Long.MIN_VALUE;
		return (long)intermediate;
	}

	private static Object coerceDouble(double value, Class<?> type, boolean coerceToString) {
		if (type == byte.class)
			return (byte)roundToInt(value);
		if (type == char.class)
			return (char)0;
		if (type == short.class)
			return (short)roundToInt(value);
		if (type == int.class)
			return roundToInt(value);
		if (type == long.class)
			return roundToLong(value);
		if (type == float.class)
			return (float)value;
		if (type == double.class)
			return value;
		if (type == String.class)
			return coerceToString ? formatG6(value) : null;
		if (type == boolean.class)
			return false;
		return null;
	}

	private static Object coerceBoolean(boolean value, Class<?> type, boolean coerceToString) {
		if (type == boolean.class)
			return value;
		if (type == String.class)
			return coerceToString ? (value ? "true" : "false") : null;
		return zero(type);
	}

	private static Object coerceString(String value, Class<?> type) {
		if (type == String.class)
			return value;
		return zero(type);
	}

	private static Object coerceNullOrUndefined(boolean undefined, Class<?> type, boolean coerceToString) {
		if (type == String.class)
			return coerceToString && undefined ? "undefined" : null;
		return zero(type);
	}

	private Object coerceObject(Object value, Class<?> type, boolean coerceToString) throws CoercionError {
		if (isObjectType(type)) {
			if (!(value instanceof ObjectId))
				return null;
			Object object = objectOf(((ObjectId)value).id);
			if (object == null || type.isInstance(object))
				return object;
			throw new CoercionError();
		}
		if (type == String.class)
			return coerceToString ? "undefined" : null;
		if (type.isArray()) {
			if (value instanceof Map)
				return coerceDictionaryToArray((Map<String, Object>)value, type.getComponentType());
			if (value instanceof List)
				return coerceListToArray((List<Object>)value, type.getComponentType());
			return null;
		}
		return zero(type);
	}

	private Object coerceListToArray(List<Object> list, Class<?> component) throws CoercionError {
		if (component.isArray() || isObjectType(component))
			return null;
		Object result = Array.newInstance(component, list.size());
		for (int i = 0; i < list.size(); i++)
			Array.set(result, i, coerce(list.get(i), component, false));
		return result;
	}

	private Object coerceDictionaryToArray(Map<String, Object> dictionary, Class<?> component) throws CoercionError {
		if (component.isArray() || isObjectType(component))
			return null;
		if (!dictionary.containsKey("length"))
			return null;
		Object lengthValue = dictionary.get("length");
		int length = -1;
		if (lengthValue instanceof Long) {
			long l = (Long)lengthValue;
			if (l >= 0 && l <= Integer.MAX_VALUE)
				length = (int)l;
		} else if (lengthValue instanceof Double) {
			double d = (Double)lengthValue;
			if (d >= 0.0 && d <= Integer.MAX_VALUE)
				length = (int)d;
		}
		if (length == -1)
			return null;
		Object result = Array.newInstance(component, length);
		for (int i = 0; i < length; i++) {
			String key = Integer.toString(i);
			Array.set(result, i, coerce(dictionary.containsKey(key) ? dictionary.get(key) : null, component, false));
		}
		return result;
	}

	// Chromium formats with "%.6lg".
	static String formatG6(double value) {
		if (Double.isNaN(value))
			return "nan";
		if (Double.isInfinite(value))
			return value > 0 ? "inf" : "-inf";
		if (value == 0)
			return (1 / value < 0) ? "-0" : "0";
		BigDecimal rounded = new BigDecimal(value).round(new MathContext(6, RoundingMode.HALF_EVEN));
		int exponent = rounded.precision() - rounded.scale() - 1;
		String text;
		if (exponent < -4 || exponent >= 6) {
			BigDecimal mantissa = rounded.movePointLeft(exponent);
			text = stripZeros(mantissa.setScale(5, RoundingMode.HALF_EVEN).toPlainString());
			text += (exponent < 0 ? "e-" : "e+") + (Math.abs(exponent) < 10 ? "0" : "") + Math.abs(exponent);
		} else {
			text = stripZeros(rounded.setScale(Math.max(5 - exponent, 0), RoundingMode.HALF_EVEN).toPlainString());
		}
		return text;
	}

	private static String stripZeros(String text) {
		if (text.indexOf('.') < 0)
			return text;
		int end = text.length();
		while (text.charAt(end - 1) == '0')
			end--;
		if (text.charAt(end - 1) == '.')
			end--;
		return text.substring(0, end);
	}
}
