package cn.paperfly.workbench.activation;

final class ActivationPresentation {
    enum PrimaryAction { CONNECT,ENTER_WORKBENCH }
    private ActivationPresentation(){}
    /** Never paired and not connected another way: lead with pairing instead of reconnecting. */
    static boolean firstPairing(boolean paired,boolean ready){return !paired&&!ready;}
    static String discoveredHint(boolean pairingPortFound,boolean paired){
        if(pairingPortFound)return "已发现配对端口，请在通知中输入配对码。";
        return paired?"已发现连接端口，可以直接连接。"
                :"已发现连接端口。首次使用请点“开始首次配对”，已配对过可直接连接。";
    }
    static PrimaryAction primaryAction(boolean ready){return ready?PrimaryAction.ENTER_WORKBENCH:PrimaryAction.CONNECT;}
}
