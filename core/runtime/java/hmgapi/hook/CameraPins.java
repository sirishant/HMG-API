package hmgapi.hook;

// SHA-256 of the 2.1.1.1 provider's 100x100 normal, selected and pressed ARGB planes.
final class CameraPins {
    private CameraPins() {}
    static String digest(String key) {
        if (key == null) return null;
        switch (key) {
            case "avm_3d_view": return "b674c6a68d576a257c7382b55f06909780bb05b2a027e49030634467c4d03746";
            case "avm_front_01": return "867fd4e945e86401eab3a17361441a69320cee694bbc081ee88f2ae75d1c3ed9";
            case "avm_front_02": return "56d414137148ba2789f219dac8c0c9bddcff9ccd1738921387969dd0ed528013";
            case "avm_front_03": return "53a8badd9621dd4aae1e2403c7eac1d8369c5318eff431574df034f164acf8d6";
            case "avm_home": return "c84ee03924f85132ceeff2b3be6ab4260e70bed2a2fc565cce6c3506597cc082";
            case "avm_rear_01": return "633665d7f916c42d0ccae5c98cf0e70498735e682462c57e83f77a95bb1c1359";
            case "avm_rear_02": return "facc368668e2e7582409dfe34d454132de825ea392078ab4f18a1fcce2d6e9b3";
            case "avm_rear_03": return "aa8b21466d39ee129f3049036fa726855ca16aac7eb12cb5080cd76e318a7334";
            case "avm_rear_ass": return "ee2241e45ea2dbe8875560f1063f19c0ab63de855707d1e501aca234a5713c7c";
            case "avm_rear_ass_top": return "898ab046e6654ca99431a1fabe49578f76099960f5ffa178e24af4267529d96f";
            case "avm_setting": return "43132e192b6bdd5bab46e068a1713b8a1769c8f63f5de14b90b30956b4643af8";
            case "menu_front_01": return "13360a24ef32f1bd3b1d630e4b68f6529c725a4d35c9e9d92b8ed7674e8f38ae";
            case "menu_front_02": return "962500935122303fc7d6d9ce9efccccfeebc591ff01f3af116d30bd0874ea53c";
            case "menu_front_03": return "0d98a2141f7ae64557223e49773535ff003fdfe0da08ab598f7f0cd8d64d61e0";
            case "menu_rear_01": return "e0798afecf31efe95712caf7f727d6fa4a9f08c77eaee8ac9542587e0a28e1c2";
            case "menu_rear_02": return "81452ed37d6702f72cf91cbbbd125b537294543d3866275b66abd11fcdf28724";
            case "menu_rear_03": return "7c9dbda57b47cf16e5f9c20018f9c0b001db55e1093a86afaf9b408d79e7dd74";
            case "menu_rear_ass": return "4b9760db4160175c807bb51aa17f8b3c3213f08e1356331d1ef2dcb7a9503478";
            case "menu_rear_ass_top": return "990d899a7a08dbf3930202213ebdf38a258b80c8b27786b3693d837a47fed4dc";
            default: return null;
        }
    }
}
