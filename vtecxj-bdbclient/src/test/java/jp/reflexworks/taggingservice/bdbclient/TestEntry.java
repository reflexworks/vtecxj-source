package jp.reflexworks.taggingservice.bdbclient;

import java.util.List;

import jp.reflexworks.atom.api.Condition;
import jp.reflexworks.atom.entry.EntryBase;

/**
 * テスト用Entry.
 * ATOM標準項目だけを使用する。
 */
class TestEntry extends EntryBase {

	private static final long serialVersionUID = 1L;

	@Override
	public Object getValue(String fieldname) {
		return null;
	}

	@Override
	public void encrypt(Object cipher) {
	}

	@Override
	public void decrypt(Object cipher) {
	}

	@Override
	public boolean isMatch(Condition[] conditions) {
		return true;
	}

	@Override
	public int getsize() {
		return 0;
	}

	@Override
	public boolean validate(String uid, List<String> groups) {
		return true;
	}

	@Override
	public void maskprop(String uid, List<String> groups) {
	}

}
