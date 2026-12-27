package dev.ccnc.common;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Korean names for the labels a driver sees most: Home's app tiles and welcome-page cards, and Setup's menus
 * (issue #27). Applied only where text is drawn ({@link #t}), never to the strings ccNC stores or compares, so
 * keys, saved layouts and tab lookups stay English. Any other language, or a word not in the list, is left as is.
 * Wording follows the stock Korean Gen5W screens where they have one.
 */
public final class Lang {
    private Lang() {}

    private static final Map<String, String> KO = new HashMap<String, String>();
    static {
        String[][] w = {
                // Home: app tiles (Curated) and stock apps with an English-only label
                {"Phone Projection", "폰 프로젝션"}, {"Phone", "전화"}, {"Voice Memo", "음성 메모"},
                {"Weather", "날씨"}, {"Setup", "설정"}, {"Navigation", "내비게이션"}, {"Radio", "라디오"},
                {"Media", "미디어"}, {"Bluetooth Audio", "블루투스 오디오"}, {"USB Music", "USB 음악"},
                {"Climate", "공조"}, {"EV", "EV"}, {"Plug-in Hybrid", "플러그인 하이브리드"}, {"Bluelink", "블루링크"},
                {"Profile", "프로필"}, {"Sounds of Nature", "자연의 소리"}, {"HD Radio Data", "HD 라디오 데이터"},
                {"Rear Seat", "뒷좌석"}, {"Vehicle Settings", "차량 설정"}, {"Bluetooth Settings", "블루투스 설정"},
                {"Wi-Fi Settings", "Wi-Fi 설정"}, {"Display Settings", "화면 설정"}, {"Sound Settings", "사운드 설정"},
                {"General Settings", "일반 설정"}, {"Screen Theme", "화면 테마"}, {"Button Settings", "버튼 설정"},
                {"Bluelink Settings", "블루링크 설정"}, {"Edit Home Icons", "홈 아이콘 편집"}, {"Maintenance", "차량 관리"},
                {"Voice Dialer", "음성 다이얼"}, {"Dev Tools", "개발자 도구"}, {"MusicStreaming", "음악 스트리밍"},
                {"Music Streaming", "음악 스트리밍"},
                // Home: welcome-page cards and their chooser
                {"Phone & Now Playing", "전화 및 재생 정보"}, {"EV Battery", "EV 배터리"}, {"Battery", "배터리"},
                {"Left Card", "왼쪽 카드"}, {"Right Card", "오른쪽 카드"},
                {"Dynamic", "다이내믹"}, {"Trip", "주행 정보"}, {"Weekly Trips", "주간 주행"}, {"Last 7 Days", "최근 7일"}, {"Charging", "충전 중"}, {"Apps", "앱"},
                {"Choose what this card on the welcome page shows.", "웰컴 화면의 이 카드에 표시할 항목을 선택하세요."},
                // Setup: hub and Vehicle menus
                {"Vehicle", "차량"}, {"Driver Assistance", "운전자 보조"}, {"Drive Mode", "주행 모드"},
                {"Cluster", "클러스터"}, {"Seat", "시트"}, {"Lights", "라이트"}, {"Door", "도어"},
                {"Convenience", "편의 기능"}, {"Display", "화면"}, {"Sound", "사운드"}, {"General", "일반"},
                {"Bluetooth", "블루투스"}, {"Wi-Fi", "Wi-Fi"}, {"Appearance", "화면 스타일"}, {"Theme", "테마"},
                {"Buttons", "버튼"}, {"Voice Recognition", "음성 인식"}, {"Device Connections", "기기 연결"},
                {"Data Network", "데이터 네트워크"}, {"User Profile", "사용자 프로필"}, {"Date and Time", "날짜 및 시간"},
                {"Language", "언어"}, {"Keyboard", "키보드"}, {"Units", "단위"}, {"Screen Saver", "화면 보호기"},
                {"ccNC System Changes", "ccNC 시스템 변경"}, {"Home Screen", "홈 화면"}, {"Fonts", "글꼴"},
                {"Max. % Charge", "최대 충전량"}, {"Charging Current", "충전 전류"},
                {"Battery Conditioning Mode", "배터리 컨디셔닝 모드"}, {"Utility Mode", "유틸리티 모드"},
                {"Smart Regeneration System", "스마트 회생 시스템"},
                {"Daylight Saving Time", "서머타임"}, {"Automatic Daylight Saving Time", "서머타임 자동 설정"},
                {"On", "켜짐"}, {"Off", "꺼짐"},
                {"It can't be set automatically yet. Set it yourself.", "아직 자동으로 설정할 수 없습니다. 직접 설정하세요."},
                {"Set this yourself, or choose the time zone you're in.", "직접 설정하거나 현재 위치의 시간대를 선택하세요."},
        };
        for (String[] p : w) KO.put(p[0], p[1]);
    }

    /** True when the unit is set to Korean. */
    public static boolean korean() { return "ko".equals(Locale.getDefault().getLanguage()); }

    /** A text used in one place only: {@code ko} when the unit is in Korean, else {@code en}. */
    public static String t(String en, String ko) { return korean() ? ko : en; }

    /** {@code en} as the driver should read it: the Korean name when the unit is in Korean and there is one. */
    public static String t(String en) {
        if (en == null || !korean()) return en;
        String k = KO.get(en);
        if (k != null) return k;
        if (en.endsWith(" (stock)")) {   // "Radio (stock)": the stock app beside the ccNC one
            String b = KO.get(en.substring(0, en.length() - 8));
            if (b != null) return b + " (기본)";
        }
        return en;
    }
}
