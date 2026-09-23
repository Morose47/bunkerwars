sh ./gradlew clean build
echo "Moving plugin to test server!"
mv -f ./build/libs/BunkerWars-3.5.0.jar "/home/morose/Desktop/TNT Wars/plugins/BunkerWars-3.5.0.jar"

echo "Compiled at $(date +"%I:%M %p %B %e %Y" | sed -E 's/  / /g')"
