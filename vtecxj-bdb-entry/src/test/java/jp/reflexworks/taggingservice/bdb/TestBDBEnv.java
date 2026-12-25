package jp.reflexworks.taggingservice.bdb;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.stream.Stream;

import jp.reflexworks.atom.mapper.FeedTemplateMapper;
import jp.reflexworks.taggingservice.api.BaseReflexEnv;
import jp.reflexworks.taggingservice.api.ReflexStatic;
import jp.reflexworks.taggingservice.env.BDBEnvConst;
import jp.reflexworks.taggingservice.env.BDBEnvManager;

/**
 * テスト用BDB環境.
 * 一時ディレクトリに実際のBDB環境を作成する。
 */
class TestBDBEnv {

	/** BDBデータ格納ディレクトリ */
	private final Path dir;

	/**
	 * BDB環境を開始する.
	 */
	TestBDBEnv() throws Exception {
		dir = Files.createTempDirectory("bdbtest");
		FeedTemplateMapper mapper = new FeedTemplateMapper(
				new String[] {"_test"}, null, 30, "testkey");
		// 設定値は、BDBデータ格納ディレクトリ以外はデフォルト値を返す。
		BaseReflexEnv env = (BaseReflexEnv)Proxy.newProxyInstance(
				TestBDBEnv.class.getClassLoader(), new Class<?>[] {BaseReflexEnv.class},
				(proxy, method, args) -> {
					if ("getResourceMapper".equals(method.getName()) ||
							"getAtomResourceMapper".equals(method.getName())) {
						return mapper;
					}
					if (!method.getName().startsWith("getSystemProp")) {
						throw new UnsupportedOperationException(method.getName());
					}
					if (BDBEnvConst.BDB_DIR.equals(args[0])) {
						return dir.toString();
					}
					return args.length > 1 ? args[1] : null;
				});
		ReflexStatic.setEnv(env);
		new BDBEnvManager().init();
	}

	/**
	 * BDB環境を終了し、データを削除する.
	 */
	void close() throws IOException {
		new BDBEnvManager().close();
		ReflexStatic.close();
		try (Stream<Path> paths = Files.walk(dir)) {
			paths.sorted(Comparator.reverseOrder()).map(Path::toFile).forEach(File::delete);
		}
	}

}
