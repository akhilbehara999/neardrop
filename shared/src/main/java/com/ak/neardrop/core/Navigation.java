package com.ak.neardrop.core;

import java.util.Locale;

/** Translate navigation keys only. File names and peer labels are never lookup keys. */
public final class Navigation {
    private Navigation(){}
    private static final String[][] labels={
        {"Home","होम","హోమ్"},{"Send","भेजें","పంపండి"},{"Receive","पाएँ","స్వీకరణ"},
        {"Transfers","ट्रांसफ़र","బదిలీలు"},{"Settings","सेटिंग्स","సెట్టింగులు"},
        {"Send files","फ़ाइलें भेजें","ఫైళ్లు పంపండి"},{"Receive files","फ़ाइलें पाएँ","ఫైళ్లు స్వీకరించండి"},
        {"Nearby devices","आसपास के डिवाइस","సమీప పరికరాలు"},{"Find devices","खोजें","వెతకండి"}
    };
    public static String label(String key){
        String lang=Locale.getDefault().getLanguage();
        int index="hi".equals(lang)?1:"te".equals(lang)?2:0;
        if(index!=0)for(String[] row:labels)if(row[0].equals(key))return row[index];
        return key;
    }
}
