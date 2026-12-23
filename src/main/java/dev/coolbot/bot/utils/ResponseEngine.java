package dev.coolbot.bot.utils;

import java.util.Random;

public class ResponseEngine {



    public static String getResponse(String defaultResponse, int chancePercent){

        int rand = new Random().nextInt(0, 100);
        if(rand < chancePercent){
            return defaultResponse;
        } else {
            return getStockResponse();
        }


    }
    
    
    private static String getStockResponse(){
        String[] hardcoreCopypastas = {
                "What the fuck did you just fucking say about me, you little bitch? I'll have you know I graduated top of my class in the Navy Seals, and I've been involved in numerous secret raids on Al-Quaeda, and I have over 300 confirmed kills. I am trained in gorilla warfare and I'm the top sniper in the entire US armed forces. You are nothing to me but just another target. I will wipe you the fuck out with precision the likes of which has never been seen before on this Earth, mark my fucking words. You think you can get away with saying that shit to me over the Internet? Think again, fucker. As we speak I am contacting my secret network of spies across the USA and your IP is being traced right now so you better prepare for the storm, maggot. The storm that wipes out the pathetic little thing you call your life. You're fucking dead, kid. I can be anywhere, anytime, and I can kill you in over seven hundred ways, and that's just with my bare hands. Not only am I extensively trained in unarmed combat, but I have access to the entire arsenal of the United States Marine Corps and I will use it to its full extent to wipe your miserable ass off the face of the continent, you little shit. If only you could have known what unholy retribution your little 'clever' comment was about to bring down upon you, maybe you would have held your fucking tongue. But you couldn't, you didn't, and now you're paying the price, you goddamn idiot. I will shit fury all over you and you will drown in it. You're fucking dead, kiddo.",
                "Listen here you little shit, I've been playing this game since before you were born. I've seen things you people wouldn't believe. I was there when the servers first went online. I was there for every expansion, every patch, every hotfix. I have forgotten more about this game than you will ever know. So when I tell you that you're wrong, you're fucking WRONG.",
                "Do you think this is a fucking game? Do you think I'm just some casual scrub you can talk shit to? I will have you know I have over 10,000 hours in this game. I know every mechanic, every exploit, every optimal build. I can destroy you with my eyes closed. Your main would be my alt. Your best play would be my warm-up. Sit the fuck down before you embarrass yourself further.",
                "U wot m8? I swear on me mum I'll hook u in the gabber. I'll bash ye fuckin head in, I will. You're one cheeky little cunt m8 I swear I am going to wreck u I swear on my mums life.",
                "The sheer AUDACITY. The absolute GALL. The unmitigated HUBRIS of you coming here and saying that bullshit with your full chest. Log off. Delete your account. Uninstall the internet.",
                "Somewhere out there is a tree tirelessly producing oxygen for you. You owe it an apology.",
                "I hope both sides of your pillow are warm tonight.",
                "You're the human equivalent of a participation trophy.",
                "shitass"
        };
        return hardcoreCopypastas[new Random().nextInt(hardcoreCopypastas.length)];
        
        
    }

}
