package jp.reflexworks.taggingservice.passkey;

import java.io.IOException;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import jp.reflexworks.atom.entry.FeedBase;
import jp.reflexworks.servlet.HttpStatus;
import jp.reflexworks.taggingservice.api.ReflexRequest;
import jp.reflexworks.taggingservice.api.ReflexResponse;
import jp.reflexworks.taggingservice.api.ReflexServletBase;
import jp.reflexworks.taggingservice.api.RequestInfo;
import jp.reflexworks.taggingservice.api.RequestParam;
import jp.reflexworks.taggingservice.exception.IllegalParameterException;
import jp.reflexworks.taggingservice.exception.MethodNotAllowedException;
import jp.reflexworks.taggingservice.util.LogUtil;
import jp.reflexworks.taggingservice.util.MessageUtil;
import jp.reflexworks.taggingservice.util.TaggingEntryUtil;

/**
 * Passkey サーブレット (/k/*).
 * 未ログインで呼び出すログインAPIを処理する。
 * <ul>
 * <li>POST /k/login_options : ログインオプション取得</li>
 * <li>POST /k/login : ログイン</li>
 * </ul>
 */
public class PasskeyServlet extends ReflexServletBase {

	/** ロガー. */
	private Logger logger = LoggerFactory.getLogger(this.getClass());

	/**
	 * GETメソッド処理
	 * @param httpReq リクエスト
	 * @param httpResp レスポンス
	 */
	@Override
	public void doGet(HttpServletRequest httpReq, HttpServletResponse httpResp)
	throws IOException {
		throw new MethodNotAllowedException("Method not allowed. " + httpReq.getMethod());
	}

	/**
	 * POSTメソッド処理
	 * @param httpReq リクエスト
	 * @param httpResp レスポンス
	 */
	@Override
	public void doPost(HttpServletRequest httpReq, HttpServletResponse httpResp)
	throws IOException {
		if (!(httpReq instanceof ReflexRequest)) {
			logger.warn("[doPost] HttpServletRequest is not ReflexRequest. " + httpReq.getClass().getName());
			return;
		}
		if (!(httpResp instanceof ReflexResponse)) {
			logger.warn("[doPost] HttpServletResponse is not ReflexResponse. " + httpResp.getClass().getName());
			return;
		}

		ReflexRequest req = (ReflexRequest)httpReq;
		ReflexResponse resp = (ReflexResponse)httpResp;
		RequestParam param = (RequestParam)req.getRequestType();
		RequestInfo requestInfo = req.getRequestInfo();
		if (param == null) {
			return;
		}
		if (logger.isTraceEnabled()) {
			logger.info(LogUtil.getRequestInfoStr(requestInfo) + "doPost start");
		}
		PasskeyBlogic blogic = new PasskeyBlogic();
		try {
			String uri = req.getPathInfo();
			// 最上位の階層は"/"のため、0番目は""が設定される。
			String[] uriParts = TaggingEntryUtil.getUriParts(uri);
			if (uriParts == null || uriParts.length != 2) {
				throw new IllegalParameterException("Invalid parameter. " + uri);
			}
			String action = uriParts[1];

			if (PasskeyConst.ACTION_LOGIN_OPTIONS.equals(action)) {
				// ログインオプション取得
				if (logger.isInfoEnabled()) {
					logger.info(LogUtil.getRequestInfoStr(requestInfo) + "login_options");
				}
				FeedBase retFeed = blogic.getLoginOptions(req);
				if (retFeed != null) {
					doResponse(req, resp, retFeed, HttpStatus.SC_OK);
				} else {
					// 回数制限超過
					doResponse(req, resp, MessageUtil.createMessageFeed(
							PasskeyConst.MSG_TOO_MANY_REQUESTS, req.getServiceName()),
							HttpStatus.SC_TOO_MANY_REQUESTS);
				}

			} else if (PasskeyConst.ACTION_LOGIN.equals(action)) {
				// ログイン (レスポンスはblogicで返す)
				if (logger.isInfoEnabled()) {
					logger.info(LogUtil.getRequestInfoStr(requestInfo) + "login");
				}
				blogic.login(req, resp, req.getFeed());

			} else {
				throw new IllegalParameterException("Invalid action. " + action);
			}

		} catch (Throwable e) {
			throw new IOException(e);
		}
	}

	/**
	 * PUTメソッド処理
	 * @param httpReq リクエスト
	 * @param httpResp レスポンス
	 */
	@Override
	public void doPut(HttpServletRequest httpReq, HttpServletResponse httpResp)
	throws IOException {
		throw new MethodNotAllowedException("Method not allowed. " + httpReq.getMethod());
	}

	/**
	 * DELETEメソッド処理
	 * @param httpReq リクエスト
	 * @param httpResp レスポンス
	 */
	@Override
	public void doDelete(HttpServletRequest httpReq, HttpServletResponse httpResp)
	throws IOException {
		throw new MethodNotAllowedException("Method not allowed. " + httpReq.getMethod());
	}

}
