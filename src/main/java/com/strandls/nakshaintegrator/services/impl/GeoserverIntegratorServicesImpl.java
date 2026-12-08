package com.strandls.nakshaintegrator.services.impl;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.apache.http.Header;
import org.apache.http.HttpEntity;
import org.apache.http.NameValuePair;
import org.apache.http.client.config.RequestConfig;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.client.utils.HttpClientUtils;
import org.apache.http.client.utils.URIBuilder;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.impl.client.HttpClients;
import org.apache.http.impl.conn.PoolingHttpClientConnectionManager;
import org.apache.http.message.BasicNameValuePair;
import org.apache.http.util.EntityUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.inject.Inject;
import com.strandls.authentication_utility.util.PropertyFileUtil;
import com.strandls.nakshaintegrator.services.GeoserverIntegratorServices;
import com.strandls.user.controller.UserServiceApi;

public class GeoserverIntegratorServicesImpl implements GeoserverIntegratorServices {

	@Inject
	private UserServiceApi userServiceApi;

	private final Logger logger = LoggerFactory.getLogger(GeoserverIntegratorServicesImpl.class);

	private static final int CONNECT_TIMEOUT_MS = 10_000;
	private static final int SOCKET_TIMEOUT_MS = 120_000;

	private static final PoolingHttpClientConnectionManager CONNECTION_MANAGER = new PoolingHttpClientConnectionManager();
	static {
		CONNECTION_MANAGER.setMaxTotal(100);
		CONNECTION_MANAGER.setDefaultMaxPerRoute(32);
	}

	private static final CloseableHttpClient HTTP_CLIENT = HttpClients.custom()
			.setConnectionManager(CONNECTION_MANAGER)
			.setDefaultRequestConfig(RequestConfig.custom()
					.setConnectTimeout(CONNECT_TIMEOUT_MS)
					.setConnectionRequestTimeout(CONNECT_TIMEOUT_MS)
					.setSocketTimeout(SOCKET_TIMEOUT_MS)
					.build())
			.build();

	private byte[] getRequest(String uri, List<NameValuePair> params) {
		return getRequest(uri, params, false);
	}

	private byte[] getRequest(String uri, List<NameValuePair> params, boolean requireImage) {

		CloseableHttpResponse response = null;
		byte[] byteArrayResponse = null;

		String host = PropertyFileUtil.fetchProperty("config.properties", "nakshaApiHost");
		String portalId = PropertyFileUtil.fetchProperty("config.properties", "portalId");
		String apikey = PropertyFileUtil.fetchProperty("config.properties", "nakshaApiKey");
		String scheme = PropertyFileUtil.fetchProperty("config.properties", "nakshaApiScheme");

		try {
			URIBuilder builder = new URIBuilder();
			builder.setScheme(scheme).setHost(host).setPath(uri);

			if (params != null)
				builder.setParameters(params);
			URI requestUri = builder.build();
			HttpGet request = new HttpGet(requestUri);

			request.setHeader("Portal-Id", portalId);
			request.setHeader("api-key", apikey);

			response = HTTP_CLIENT.execute(request);
			int statusCode = response.getStatusLine().getStatusCode();
			HttpEntity entity = response.getEntity();

			if (entity != null) {
				byteArrayResponse = EntityUtils.toByteArray(entity);
				EntityUtils.consume(entity);
			}

			if (statusCode < 200 || statusCode >= 300) {
				logger.error("Upstream request to {} failed with status {}", uri, statusCode);
				return new byte[0];
			}

			if (requireImage) {
				Header contentTypeHeader = response.getFirstHeader("Content-Type");
				String contentType = contentTypeHeader != null ? contentTypeHeader.getValue() : null;
				boolean isImageContentType = contentType == null
						|| contentType.toLowerCase(Locale.ROOT).startsWith("image/");
				if (!isImageContentType || byteArrayResponse == null || byteArrayResponse.length == 0
						|| byteArrayResponse[0] == '<') {
					String snippet = byteArrayResponse != null
							? new String(byteArrayResponse, StandardCharsets.UTF_8)
							: "";
					if (snippet.length() > 200) {
						snippet = snippet.substring(0, 200);
					}
					logger.error("Invalid image response from {} (contentType={}): {}", uri, contentType, snippet);
					return new byte[0];
				}
			}

		} catch (Exception e) {
			logger.error("Error while trying to send request at URL {}: {}", uri, e.getMessage());
			return new byte[0];
		} finally {
			HttpClientUtils.closeQuietly(response);
		}

		return byteArrayResponse != null ? byteArrayResponse : new byte[0];
	}

	@Override
	public String getStyles(String workspace, String id) {
		String uri = "/naksha-api/api/geoserver/workspaces/" + workspace + "/styles/" + id;
		byte[] ans = getRequest(uri, null);
		return new String(ans, StandardCharsets.UTF_8);
	}

	@Override
	public byte[] getTyles(String layer, String z, String y, String x) {
		String uri = "/naksha-api/api/geoserver/gwc/service/tms/1.0.0/" + layer + "@EPSG%3A900913@pbf/" + z + "/" + x
				+ "/" + y + ".pbf";
		return getRequest(uri, null);
	}

	@Override
	public byte[] getThumbnails(String layer, String workspace, String bbox, String width, String height, String srs) {
		String uri = "/naksha-api/api/geoserver/thumbnails/" + workspace + "/" + layer;
		ArrayList<NameValuePair> params = new ArrayList<>();
		if (bbox != null && !bbox.isBlank()) {
			params.add(new BasicNameValuePair("bbox", bbox));
		}
		params.add(new BasicNameValuePair("width", width));
		params.add(new BasicNameValuePair("height", height));
		params.add(new BasicNameValuePair("srs", srs));

		return getRequest(uri, params, true);
	}

	public byte[] getPng(String bbox, String width, String height, String srs, String layers) {
		String uri = "/naksha-api/api/geoserver/wms";
		ArrayList<NameValuePair> params = new ArrayList<>();
		if (bbox != null && !bbox.isBlank()) {
			params.add(new BasicNameValuePair("bbox", bbox));
		}
		params.add(new BasicNameValuePair("width", width));
		params.add(new BasicNameValuePair("height", height));
		params.add(new BasicNameValuePair("srs", srs));
		params.add(new BasicNameValuePair("layers", layers));

		return getRequest(uri, params, true);
	}
}
