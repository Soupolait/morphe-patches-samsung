package app.bigyank.extension.shealth;

import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class OsmMapRuntime {
    private static final Logger LOG = Logger.getLogger("SamsungHealth");
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final String HTML = """
            <!doctype html>
            <html>
            <head>
              <meta charset="utf-8">
              <meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no">
              <link rel="stylesheet" href="https://unpkg.com/leaflet@1.9.4/dist/leaflet.css">
              <style>
                html,body,#map{width:100%;height:100%;margin:0;padding:0;background:#e8e8e8;overflow:hidden}
                .leaflet-control-attribution{font-size:10px}
              </style>
            </head>
            <body>
              <div id="map"></div>
              <script src="https://unpkg.com/leaflet@1.9.4/dist/leaflet.js"></script>
              <script>
                var shealthMap=null;
                var shealthLayers=[];
                function shealthInit(){
                  if(shealthMap)return true;
                  if(typeof L === 'undefined')return false;
                  shealthMap=L.map('map',{zoomControl:true,attributionControl:true}).setView([0,0],2);
                  L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png',{
                    maxZoom:19,
                    attribution:'© OpenStreetMap contributors'
                  }).addTo(shealthMap);
                  return true;
                }
                function shealthAddPolyline(points,color,width){
                  if(!shealthInit())return false;
                  var latlngs=points.map(function(p){return [p[0],p[1]]});
                  var line=L.polyline(latlngs,{color:color,weight:width||4,opacity:0.9}).addTo(shealthMap);
                  shealthLayers.push(line);
                  return true;
                }
                function shealthAddMarker(lat,lng,title,snippet,color){
                  if(!shealthInit())return false;
                  var marker=L.marker([lat,lng]).addTo(shealthMap);
                  if(title||snippet)marker.bindPopup((title||'')+(snippet?'<br>'+snippet:''));
                  shealthLayers.push(marker);
                  return true;
                }
                function shealthAddCircle(lat,lng,radius,strokeColor,strokeWidth,fillColor){
                  if(!shealthInit())return false;
                  var circle=L.circle([lat,lng],{radius:radius,color:strokeColor,weight:strokeWidth||1,
                    fillColor:fillColor,fillOpacity:0.25}).addTo(shealthMap);
                  shealthLayers.push(circle);
                  return true;
                }
                function shealthClear(){
                  if(!shealthMap)return;
                  shealthLayers.forEach(function(layer){shealthMap.removeLayer(layer)});
                  shealthLayers=[];
                }
                function shealthFit(){
                  if(!shealthMap||!shealthLayers.length)return;
                  var group=L.featureGroup(shealthLayers);
                  var bounds=group.getBounds();
                  if(bounds.isValid())shealthMap.fitBounds(bounds,{padding:[32,32],maxZoom:17});
                }
              </script>
            </body>
            </html>
            """;

    private static final Map<Object, MapSession> OWNER_SESSIONS =
            Collections.synchronizedMap(new WeakHashMap<Object, MapSession>());
    private static final Map<Object, MapSession> GOOGLE_SESSIONS =
            Collections.synchronizedMap(new WeakHashMap<Object, MapSession>());
    private static volatile MapSession currentSession;
    private static final ThreadLocal<ArrayDeque<WeakReference<Object>>> PENDING_OWNERS =
            new ThreadLocal<ArrayDeque<WeakReference<Object>>>();

    private OsmMapRuntime() {
    }

    private static final class MapSession {
        private WeakReference<Object> owner;
        private WeakReference<Object> googleMap;
        private WeakReference<View> stockView;
        private WeakReference<FrameLayout> container;
        private WeakReference<WebView> webView;
        private int stockMapType = 1;
        private boolean pageReady;
        private boolean stockFallback;
        private boolean directListenerRegistered;
        private final List<Object> polylines = new ArrayList<Object>();
        private final List<Object> markers = new ArrayList<Object>();
        private final List<Object> circles = new ArrayList<Object>();
        private int renderedPolylines;
        private int renderedMarkers;
        private int renderedCircles;
    }

    public static void beginMapView(Object owner) {
        ArrayDeque<WeakReference<Object>> owners = PENDING_OWNERS.get();
        if (owners == null) {
            owners = new ArrayDeque<WeakReference<Object>>();
            PENDING_OWNERS.set(owners);
        }
        owners.push(new WeakReference<Object>(owner));
    }

    public static View wrapMapView(View stockView) {
        ArrayDeque<WeakReference<Object>> owners = PENDING_OWNERS.get();
        WeakReference<Object> pending = owners == null ? null : owners.poll();
        if (owners != null && owners.isEmpty()) {
            PENDING_OWNERS.remove();
        }
        Object owner = pending == null ? null : pending.get();
        return wrapMapView(owner != null ? owner : stockView, stockView);
    }

    public static View wrapMapView(Object owner, View stockView) {
        try {
            return wrapMapViewInternal(owner, stockView);
        } catch (RuntimeException error) {
            LOG.log(Level.WARNING, "OpenStreetMap view wrapping failed; keeping stock map", error);
            return stockView;
        }
    }

    private static View wrapMapViewInternal(Object owner, View stockView) {
        if (owner == null || stockView == null) {
            return stockView;
        }
        MapSession existing = findOwnerSession(owner, stockView);
        if (existing != null) {
            OWNER_SESSIONS.put(owner, existing);
            currentSession = existing;
            runOnMain(() -> applyMode(existing));
            FrameLayout container = existing.container == null ? null : existing.container.get();
            return container != null ? container : stockView;
        }
        if (stockView.getParent() != null && !(stockView.getParent() instanceof ViewGroup)) {
            return stockView;
        }
        FrameLayout container = new FrameLayout(stockView.getContext());
        ViewGroup parent = (ViewGroup) stockView.getParent();
        int index = parent == null ? -1 : parent.indexOfChild(stockView);
        ViewGroup.LayoutParams stockParams = stockView.getLayoutParams();
        if (stockParams != null) {
            container.setLayoutParams(stockParams);
        } else if (parent == null) {
            container.setLayoutParams(new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));
        }
        if (parent != null) {
            parent.removeView(stockView);
            if (stockParams == null) {
                parent.addView(container, index);
            } else {
                parent.addView(container, index, stockParams);
            }
        }
        container.addView(stockView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        MapSession session = new MapSession();
        session.owner = new WeakReference<Object>(owner);
        session.stockView = new WeakReference<View>(stockView);
        session.container = new WeakReference<FrameLayout>(container);
        OWNER_SESSIONS.put(owner, session);
        currentSession = session;
        runOnMain(() -> applyMode(session));
        return container;
    }

    public static View wrapDirectMapView(Object owner) {
        try {
            return wrapDirectMapViewInternal(owner);
        } catch (RuntimeException error) {
            LOG.log(Level.WARNING, "OpenStreetMap direct view wrapping failed; keeping stock map", error);
            return null;
        }
    }

    private static View wrapDirectMapViewInternal(Object owner) {
        if (!(owner instanceof View)) {
            return null;
        }
        View stockView = (View) owner;
        MapSession existing = findOwnerSession(owner, stockView);
        if (existing != null) {
            registerDirectLifecycle(owner, stockView, existing);
            return existing.container == null ? null : existing.container.get();
        }
        if (stockView.getParent() != null && !(stockView.getParent() instanceof ViewGroup)) {
            return null;
        }
        ViewGroup parent = (ViewGroup) stockView.getParent();
        if (parent == null) {
            MAIN.post(() -> attachDirect(owner, stockView));
            return null;
        }
        View container = wrapMapView(owner, stockView);
        MapSession session = OWNER_SESSIONS.get(owner);
        if (session != null) {
            registerDirectLifecycle(owner, stockView, session);
        }
        return container;
    }

    private static void attachDirect(Object owner, View stockView) {
        if (findOwnerSession(owner, stockView) != null || !(stockView.getParent() instanceof ViewGroup)) {
            return;
        }
        wrapMapView(owner, stockView);
        MapSession session = OWNER_SESSIONS.get(owner);
        if (session != null) {
            registerDirectLifecycle(owner, stockView, session);
        }
    }

    private static void registerDirectLifecycle(Object owner, View stockView, MapSession session) {
        if (session.directListenerRegistered) {
            return;
        }
        session.directListenerRegistered = true;
        stockView.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View view) {
                MapSession attached = OWNER_SESSIONS.get(owner);
                if (attached != null) {
                    runOnMain(() -> applyMode(attached));
                }
            }

            @Override
            public void onViewDetachedFromWindow(View view) {
                MapSession detached = OWNER_SESSIONS.get(owner);
                if (detached != null) {
                    runOnMain(() -> removeWebView(detached));
                }
            }
        });
    }

    private static MapSession findOwnerSession(Object owner, View view) {
        MapSession direct = OWNER_SESSIONS.get(owner);
        if (direct != null) {
            return direct;
        }
        synchronized (OWNER_SESSIONS) {
            for (MapSession session : uniqueSessions()) {
                View stock = session.stockView == null ? null : session.stockView.get();
                FrameLayout container = session.container == null ? null : session.container.get();
                if (stock == view || (container != null && isDescendant(container, view))
                        || (stock != null && isDescendant(stock, view))) {
                    OWNER_SESSIONS.put(owner, session);
                    return session;
                }
            }
        }
        return null;
    }

    private static boolean isDescendant(View ancestor, View view) {
        View current = view;
        while (current != null) {
            if (current == ancestor) {
                return true;
            }
            if (!(current.getParent() instanceof View)) {
                return false;
            }
            current = (View) current.getParent();
        }
        return false;
    }

    public static void bindGoogleMap(Object owner, Object googleMap) {
        if (googleMap == null) {
            return;
        }
        MapSession session = owner == null ? null : OWNER_SESSIONS.get(owner);
        if (session == null) {
            session = findGoogleSession(googleMap);
        }
        if (session == null) {
            session = currentSession;
        }
        if (session == null) {
            return;
        }
        session.googleMap = new WeakReference<Object>(googleMap);
        GOOGLE_SESSIONS.put(googleMap, session);
        currentSession = session;
        MapSession boundSession = session;
        runOnMain(() -> applyMode(boundSession));
    }

    private static MapSession findGoogleSession(Object googleMap) {
        MapSession session = GOOGLE_SESSIONS.get(googleMap);
        return session != null ? session : currentSession;
    }

    public static int resolveMapType(Object googleMap, int requestedType) {
        MapSession session = findGoogleSession(googleMap);
        if (session == null) {
            return requestedType;
        }
        if (requestedType != 0) {
            session.stockMapType = requestedType;
        }
        return useOsm(session) ? 0 : requestedType;
    }

    public static void addPolyline(Object googleMap, Object options) {
        MapSession session = findGoogleSession(googleMap);
        if (session == null || options == null) {
            return;
        }
        synchronized (session) {
            session.polylines.add(options);
            renderPending(session);
        }
    }

    public static void addMarker(Object googleMap, Object options) {
        MapSession session = findGoogleSession(googleMap);
        if (session == null || options == null) {
            return;
        }
        synchronized (session) {
            session.markers.add(options);
            renderPending(session);
        }
    }

    public static void addCircle(Object googleMap, Object options) {
        MapSession session = findGoogleSession(googleMap);
        if (session == null || options == null) {
            return;
        }
        synchronized (session) {
            session.circles.add(options);
            renderPending(session);
        }
    }

    public static void clearMap(Object googleMap) {
        MapSession session = findGoogleSession(googleMap);
        if (session == null) {
            return;
        }
        synchronized (session) {
            session.polylines.clear();
            session.markers.clear();
            session.circles.clear();
            session.renderedPolylines = 0;
            session.renderedMarkers = 0;
            session.renderedCircles = 0;
            evaluate(session, "shealthClear");
        }
    }

    public static boolean shouldSkipSnapshot(Object googleMap, Object callback) {
        MapSession session = findGoogleSession(googleMap);
        return useOsm(session);
    }

    public static void destroyMapView(Object owner) {
        MapSession session = owner == null ? currentSession : OWNER_SESSIONS.remove(owner);
        if (session == null) {
            return;
        }
        Object googleMap = session.googleMap == null ? null : session.googleMap.get();
        if (googleMap != null) {
            GOOGLE_SESSIONS.remove(googleMap);
        }
        if (currentSession == session) {
            currentSession = null;
        }
        MapSession destroyedSession = session;
        runOnMain(() -> removeWebView(destroyedSession));
    }

    public static void applyMode() {
        runOnMain(() -> {
            boolean enabled = MorpheRuntime.isOpenStreetMapEnabled();
            Set<MapSession> sessions = uniqueSessions();
            for (MapSession session : sessions) {
                try {
                    if (enabled && session.stockFallback) {
                        removeWebView(session);
                        session.stockFallback = false;
                    }
                    applyMode(session);
                } catch (RuntimeException error) {
                    LOG.log(Level.WARNING, "OpenStreetMap mode change failed; keeping stock map", error);
                    useStockMap(session);
                }
            }
        });
    }

    private static Set<MapSession> uniqueSessions() {
        Set<MapSession> sessions = Collections.newSetFromMap(new IdentityHashMap<MapSession, Boolean>());
        synchronized (OWNER_SESSIONS) {
            sessions.addAll(OWNER_SESSIONS.values());
        }
        synchronized (GOOGLE_SESSIONS) {
            sessions.addAll(GOOGLE_SESSIONS.values());
        }
        MapSession current = currentSession;
        if (current != null) {
            sessions.add(current);
        }
        sessions.remove(null);
        return sessions;
    }

    private static void applyMode(MapSession session) {
        if (!MorpheRuntime.isOpenStreetMapEnabled()) {
            setWebVisible(session, false);
            restoreStockMapType(session);
            return;
        }
        if (session.stockFallback) {
            restoreStockMapType(session);
            return;
        }
        WebView webView = session.webView == null ? null : session.webView.get();
        if (webView == null) {
            webView = createWebView(session);
        }
        if (webView != null) {
            setWebVisible(session, true);
            setGoogleMapType(session, 0);
            renderPending(session);
        } else {
            restoreStockMapType(session);
        }
    }

    private static WebView createWebView(MapSession session) {
        FrameLayout container = session.container == null ? null : session.container.get();
        View stockView = session.stockView == null ? null : session.stockView.get();
        if (container == null || stockView == null) {
            return null;
        }
        try {
            WebView webView = new WebView(container.getContext());
            webView.setLayoutParams(new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));
            webView.setBackgroundColor(Color.WHITE);
            webView.getSettings().setJavaScriptEnabled(true);
            webView.getSettings().setDomStorageEnabled(false);
            webView.getSettings().setAllowFileAccess(false);
            webView.getSettings().setAllowContentAccess(false);
            webView.getSettings().setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
            webView.setWebViewClient(new WebViewClient() {
                @Override
                public void onPageFinished(WebView view, String url) {
                    super.onPageFinished(view, url);
                    view.evaluateJavascript("shealthInit()", value -> {
                        if ("true".equals(value)) {
                            session.pageReady = true;
                            renderPending(session);
                        } else {
                            useStockMap(session);
                        }
                    });
                }

                @Override
                public void onReceivedError(WebView view, WebResourceRequest request,
                        WebResourceError error) {
                    super.onReceivedError(view, request, error);
                    if (request.isForMainFrame() || String.valueOf(request.getUrl()).contains("unpkg.com")) {
                        useStockMap(session);
                    }
                }

                @Override
                public void onReceivedHttpError(WebView view, WebResourceRequest request,
                        WebResourceResponse response) {
                    super.onReceivedHttpError(view, request, response);
                    if (request.isForMainFrame() || String.valueOf(request.getUrl()).contains("unpkg.com")) {
                        useStockMap(session);
                    }
                }
            });
            container.addView(webView);
            session.webView = new WeakReference<WebView>(webView);
            session.pageReady = false;
            webView.loadDataWithBaseURL("https://localhost/", HTML, "text/html", "UTF-8", null);
            return webView;
        } catch (RuntimeException error) {
            LOG.log(Level.WARNING, "OpenStreetMap WebView initialization failed; keeping stock map", error);
            useStockMap(session);
            return null;
        }
    }

    private static void removeWebView(MapSession session) {
        WebView webView = session.webView == null ? null : session.webView.get();
        FrameLayout container = session.container == null ? null : session.container.get();
        try {
            if (webView != null) {
                webView.stopLoading();
                webView.setWebViewClient(null);
                if (container != null) {
                    container.removeView(webView);
                }
                webView.destroy();
            }
        } catch (RuntimeException error) {
            LOG.log(Level.WARNING, "OpenStreetMap WebView cleanup failed", error);
        } finally {
            session.webView = null;
            session.pageReady = false;
            session.renderedPolylines = 0;
            session.renderedMarkers = 0;
            session.renderedCircles = 0;
        }
    }

    private static void useStockMap(MapSession session) {
        runOnMain(() -> {
            session.stockFallback = true;
            setWebVisible(session, false);
            restoreStockMapType(session);
        });
    }

    private static boolean useOsm(MapSession session) {
        if (session == null || !MorpheRuntime.isOpenStreetMapEnabled() || session.stockFallback) {
            return false;
        }
        WebView webView = session.webView == null ? null : session.webView.get();
        return webView != null && webView.getVisibility() == View.VISIBLE;
    }

    private static void setWebVisible(MapSession session, boolean visible) {
        WebView webView = session.webView == null ? null : session.webView.get();
        if (webView != null) {
            try {
                webView.setVisibility(visible ? View.VISIBLE : View.GONE);
            } catch (RuntimeException error) {
                LOG.log(Level.WARNING, "OpenStreetMap could not change WebView visibility", error);
            }
        }
    }

    private static void restoreStockMapType(MapSession session) {
        setGoogleMapType(session, session.stockMapType);
    }

    private static void setGoogleMapType(MapSession session, int mapType) {
        Object googleMap = session.googleMap == null ? null : session.googleMap.get();
        if (googleMap == null) {
            return;
        }
        try {
            Method method = googleMap.getClass().getMethod("setMapType", Integer.TYPE);
            method.invoke(googleMap, mapType);
        } catch (ReflectiveOperationException | RuntimeException error) {
            LOG.log(Level.WARNING, "OpenStreetMap could not change the stock map type", error);
        }
    }

    private static void renderPending(MapSession session) {
        if (!session.pageReady || !useOsm(session)) {
            return;
        }
        synchronized (session) {
            while (session.renderedPolylines < session.polylines.size()) {
                Object options = session.polylines.get(session.renderedPolylines++);
                List<double[]> points = polylinePoints(options);
                if (points.isEmpty()) {
                    continue;
                }
                StringBuilder json = new StringBuilder("[");
                for (int index = 0; index < points.size(); index++) {
                    if (index > 0) {
                        json.append(',');
                    }
                    double[] point = points.get(index);
                    json.append('[').append(point[0]).append(',').append(point[1]).append(']');
                }
                json.append(']');
                String color = cssColor(intValue(options, "getColor", 0xff0000ff));
                float width = floatValue(options, "getWidth", 4.0f);
                evaluate(session, "shealthAddPolyline", json.toString(), color, String.valueOf(width));
            }
            while (session.renderedMarkers < session.markers.size()) {
                Object options = session.markers.get(session.renderedMarkers++);
                double[] position = latLng(invoke(options, "getPosition"));
                if (position == null) {
                    continue;
                }
                String title = stringValue(invoke(options, "getTitle"));
                String snippet = stringValue(invoke(options, "getSnippet"));
                evaluate(session, "shealthAddMarker", String.valueOf(position[0]),
                        String.valueOf(position[1]), quote(title), quote(snippet), "'#e53935'");
            }
            while (session.renderedCircles < session.circles.size()) {
                Object options = session.circles.get(session.renderedCircles++);
                double[] center = latLng(invoke(options, "getCenter"));
                if (center == null) {
                    continue;
                }
                double radius = doubleValue(options, "getRadius", 0.0);
                String stroke = cssColor(intValue(options, "getStrokeColor", 0xff0000ff));
                String fill = cssColor(intValue(options, "getFillColor", 0x550000ff));
                float width = floatValue(options, "getStrokeWidth", 1.0f);
                evaluate(session, "shealthAddCircle", String.valueOf(center[0]),
                        String.valueOf(center[1]), String.valueOf(radius), stroke,
                        String.valueOf(width), fill);
            }
            evaluate(session, "shealthFit");
        }
    }

    private static List<double[]> polylinePoints(Object options) {
        Object value = invoke(options, "getPoints");
        if (!(value instanceof List)) {
            return Collections.emptyList();
        }
        List<double[]> points = new ArrayList<double[]>();
        for (Object item : (List<?>) value) {
            double[] point = latLng(item);
            if (point != null) {
                points.add(point);
            }
        }
        return points;
    }

    private static double[] latLng(Object value) {
        if (value == null) {
            return null;
        }
        try {
            Field latitude = value.getClass().getField("latitude");
            Field longitude = value.getClass().getField("longitude");
            return new double[]{latitude.getDouble(value), longitude.getDouble(value)};
        } catch (ReflectiveOperationException | RuntimeException error) {
            return null;
        }
    }

    private static Object invoke(Object target, String name) {
        if (target == null) {
            return null;
        }
        try {
            Method method = target.getClass().getMethod(name);
            return method.invoke(target);
        } catch (ReflectiveOperationException | RuntimeException error) {
            return null;
        }
    }

    private static int intValue(Object target, String name, int fallback) {
        Object value = invoke(target, name);
        return value instanceof Number ? ((Number) value).intValue() : fallback;
    }

    private static float floatValue(Object target, String name, float fallback) {
        Object value = invoke(target, name);
        return value instanceof Number ? ((Number) value).floatValue() : fallback;
    }

    private static double doubleValue(Object target, String name, double fallback) {
        Object value = invoke(target, name);
        return value instanceof Number ? ((Number) value).doubleValue() : fallback;
    }

    private static String stringValue(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private static String cssColor(int color) {
        return String.format("'#%06x'", color & 0xffffff);
    }

    private static String quote(String value) {
        StringBuilder result = new StringBuilder("'");
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            switch (character) {
                case '\\':
                    result.append("\\\\");
                    break;
                case '\'':
                    result.append("\\'");
                    break;
                case '\n':
                    result.append("\\n");
                    break;
                case '\r':
                    result.append("\\r");
                    break;
                default:
                    result.append(character);
            }
        }
        return result.append('\'').toString();
    }

    private static void evaluate(MapSession session, String function, String... arguments) {
        runOnMain(() -> {
            WebView webView = session.webView == null ? null : session.webView.get();
            if (webView == null || !session.pageReady) {
                return;
            }
            StringBuilder script = new StringBuilder(function).append('(');
            if (arguments != null) {
                for (int index = 0; index < arguments.length; index++) {
                    if (index > 0) {
                        script.append(',');
                    }
                    script.append(arguments[index]);
                }
            }
            script.append(')');
            try {
                webView.evaluateJavascript(script.toString(), null);
            } catch (RuntimeException error) {
                LOG.log(Level.WARNING, "OpenStreetMap overlay rendering failed", error);
            }
        });
    }

    private static void runOnMain(Runnable runnable) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            runnable.run();
        } else {
            MAIN.post(runnable);
        }
    }
}
